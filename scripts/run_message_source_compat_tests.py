#!/usr/bin/env python3
"""Compile real message source/store/change/model logic against synthetic JVM boundaries.

No Gradle, network, user plugins/config, Android execution, or real message database.
Only local cached Kotlin jars are used. SQL projection is always enforced. An opt-in
strictQuery boundary also executes the finite SELECT/WHERE/ORDER/LIMIT/OFFSET grammar
used by the real Store API; shuffled synthetic rows prove direction, bounds, ties,
8000/10000 limits, main/shard parity, and the unchanged legacy three-argument cap.
"""
from pathlib import Path
import hashlib
import os
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/dev/yoo'
JAVA_PRODUCTION = [
    SOURCE / 'hooks/api/message/MessageSourceReader.java',
    SOURCE / 'utils/XmlValueReader.java',
    SOURCE / 'hooks/api/message/WeChatMessageStoreApi.java',
    SOURCE / 'hooks/api/message/WeChatMessageChangeApi.java',
]
KOTLIN_PRODUCTION = [
    SOURCE / 'hooks/api/model/WeChatMessage.kt',
    SOURCE / 'hooks/api/model/WeChatMessageTypes.kt',
    SOURCE / 'hooks/api/model/DatabaseChange.kt',
]
UI_SOURCE = SOURCE / 'hooks/items/yooextra/MessageDetailsHooker.kt'

BOUNDARIES = {
    'android/text/TextUtils.java': '''package android.text;
public final class TextUtils { public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; } }
''',
    'android/content/ContentValues.java': '''package android.content;
public final class ContentValues {
 private final java.util.Map<String,Object> values = new java.util.LinkedHashMap<>();
 public ContentValues() {} public ContentValues(ContentValues other) { values.putAll(other.values); }
 public void put(String key,Object value) { values.put(key,value); }
 public Object get(String key) { return values.get(key); }
 public boolean containsKey(String key) { return values.containsKey(key); }
 public Long getAsLong(String key) { Object v=get(key); return v==null?null:v instanceof Number?((Number)v).longValue():Long.valueOf(v.toString()); }
}
''',
    'android/database/Cursor.java': '''package android.database;
public interface Cursor { int getColumnIndex(String n); long getLong(int n); int getInt(int n); String getString(int n); boolean moveToNext(); void close(); }
''',
    'dev/yoo/dexkit/DexFinder.java': '''package dev.yoo.dexkit;
public final class DexFinder { public java.lang.reflect.Method messageClearBatchMethod; }
''',
    'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils;
public final class KavaReflector { public static Object invokeOrThrow(java.lang.reflect.Method m,Object o,Object... a) throws Exception { throw new AssertionError("Native mutation is outside this fixture"); } }
''',
    'dev/yoo/hooks/api/contact/WeChatAccountApi.java': '''package dev.yoo.hooks.api.contact;
public final class WeChatAccountApi { public String selfWxId() { return "synthetic_self"; } }
''',
    'dev/yoo/hooks/api/runtime/WeChatDatabaseApi.java': r'''package dev.yoo.hooks.api.runtime;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.*;
public final class WeChatDatabaseApi {
 public List<Map<String,Object>> rows = new ArrayList<>();
 public final List<String> queries = new ArrayList<>();
 public final List<List<String>> queryArgs = new ArrayList<>();
 public final Map<String,List<Map<String,Object>>> tableRows = new LinkedHashMap<>();
 public String talkerTable = "";
 public boolean strictQuery; // Existing source tests keep their intentionally minimal projection boundary.
 public int strictExecutions;
 public final List<String> strictErrors = new ArrayList<>();
 private static final Set<String> COLUMNS = Set.of("msgId","msgSvrId","type","status","isSend","createTime","talker","content","imgPath","reserved","transContent","flag","lvbuffer");
 private static final Set<String> NUMERIC = Set.of("msgId","msgSvrId","type","status","isSend","createTime","flag");
 private static final Pattern SELECT = Pattern.compile(
  "SELECT (.+?) FROM (`?[A-Za-z0-9_]+`?)(?: WHERE (.*?))?(?: ORDER BY (.*?))? LIMIT (\\?|[0-9]+)(?: OFFSET (\\?|[0-9]+))?");
 private static final Pattern CONDITION = Pattern.compile("([A-Za-z][A-Za-z0-9_]*)\\s*(=|>=|<=|>|<|LIKE)\\s*\\?");
 private static final Pattern ORDER = Pattern.compile("([A-Za-z][A-Za-z0-9_]*) (ASC|DESC)");
 public boolean isAvailable() { return true; }
 public android.database.Cursor rawQuery(String sql,String[] args) { throw new AssertionError("Unexpected native cursor access"); }
 public String queryFirstString(String sql,String[] args,String column) { throw new AssertionError("Unexpected scalar access"); }
 public String messageTableForTalker(String talker) { return talkerTable; }
 public String quoteTable(String table) { return "`"+table+"`"; }
 public List<String> messageTables() { return List.of("message"); }
 private AssertionError unsupported(String detail) {
  strictErrors.add(detail); return new AssertionError("Unsupported strict fixture SQL: "+detail);
 }
 private static long number(Map<String,Object> row,String key) {
  Object value=row.get(key);
  if (!(value instanceof Number)) throw new AssertionError("Synthetic numeric column missing: "+key);
  return ((Number)value).longValue();
 }
 private static String argument(String[] args,int[] cursor) {
  if (args==null || cursor[0]>=args.length) throw new AssertionError("Missing strict SQL parameter");
  return args[cursor[0]++];
 }
 private static Pattern like(String value) {
  StringBuilder regex=new StringBuilder("\\A");
  for (char c:value.toCharArray()) regex.append(c=='%'?".*":c=='_'?".":Pattern.quote(String.valueOf(c)));
  return Pattern.compile(regex.append("\\z").toString(),Pattern.DOTALL|Pattern.CASE_INSENSITIVE);
 }
 private List<Map<String,Object>> execute(String sql,String[] args) {
  Matcher select=SELECT.matcher(sql);
  if (!select.matches()) throw unsupported(sql);
  String table=select.group(2).replace("`","");
  if (!table.equals("message") && !table.equals("message_synthetic")) throw unsupported("table "+table);
  List<Map<String,Object>> input=tableRows.getOrDefault(table,rows);
  List<Predicate<Map<String,Object>>> predicates=new ArrayList<>();
  int[] cursor={0};
  if (select.group(3)!=null) {
   for (String raw:select.group(3).split(" AND ",-1)) {
    Matcher condition=CONDITION.matcher(raw);
    if (!condition.matches()) throw unsupported("predicate "+raw);
    String column=condition.group(1), operator=condition.group(2), value=argument(args,cursor);
    if (!COLUMNS.contains(column)) throw unsupported("predicate column "+column);
    if (operator.equals("LIKE") && column.equals("content")) {
     Pattern pattern=like(value);
     predicates.add(row->row.get(column)!=null && pattern.matcher(row.get(column).toString()).matches());
    } else if (column.equals("talker") && operator.equals("=")) {
     predicates.add(row->Objects.equals(row.get(column),value));
    } else if (NUMERIC.contains(column) && !operator.equals("LIKE")) {
     long bound=Long.parseLong(value);
     predicates.add(row->{
      if (row.get(column)==null) return false;
      long actual=number(row,column);
      return switch(operator) {case "="->actual==bound;case ">"->actual>bound;case "<"->actual<bound;
       case ">="->actual>=bound;case "<="->actual<=bound;default->throw new AssertionError("Unsupported numeric operator");};
     });
    } else throw unsupported("predicate shape "+raw);
   }
  }
  Comparator<Map<String,Object>> comparator=null;
  if (select.group(4)!=null) {
   for (String raw:select.group(4).split(",\\s*",-1)) {
    Matcher ordering=ORDER.matcher(raw);
    if (!ordering.matches() || !NUMERIC.contains(ordering.group(1))) throw unsupported("ordering "+raw);
    String column=ordering.group(1);
    Comparator<Map<String,Object>> key=Comparator.comparingLong(row->number(row,column));
    if (ordering.group(2).equals("DESC")) key=key.reversed();
    comparator=comparator==null?key:comparator.thenComparing(key);
   }
  }
  int limit=Integer.parseInt(select.group(5).equals("?")?argument(args,cursor):select.group(5));
  int offset=select.group(6)==null?0:Integer.parseInt(select.group(6).equals("?")?argument(args,cursor):select.group(6));
  if (limit<0 || offset<0 || cursor[0]!=(args==null?0:args.length)) throw unsupported("parameter count or limit/offset");
  List<Map<String,Object>> matched=new ArrayList<>();
  for (Map<String,Object> row:input) if (predicates.stream().allMatch(predicate->predicate.test(row))) matched.add(row);
  if (comparator!=null) matched.sort(comparator);
  int from=Math.min(offset,matched.size()), to=(int)Math.min((long)matched.size(),(long)from+limit);
  strictExecutions++;
  return new ArrayList<>(matched.subList(from,to));
 }
 public List<Map<String,Object>> query(String sql,String[] args) {
  queries.add(sql);queryArgs.add(args==null?List.of():List.copyOf(Arrays.asList(args.clone())));
  if (!sql.startsWith("SELECT ") || !sql.contains(" FROM ")) throw unsupported(sql);
  String projection = sql.substring(7,sql.indexOf(" FROM "));
  List<String> names=new ArrayList<>();
  if (!projection.equals("*")) for (String raw:projection.split(",")) {
   String name=raw.trim();
   if (!COLUMNS.contains(name)) throw unsupported("projected column "+name);
   names.add(name);
  }
  List<Map<String,Object>> result = new ArrayList<>();
  for (Map<String,Object> row : strictQuery?execute(sql,args):rows) {
   if (projection.equals("*")) { result.add(new LinkedHashMap<>(row)); continue; }
   Map<String,Object> selected = new LinkedHashMap<>();
   for (String name:names) selected.put(name,row.get(name));
   result.add(selected);
  }
  return result;
 }
}
''',
}

LISTENER = '''package dev.yoo.hooks.api.runtime;
import dev.yoo.hooks.api.model.DatabaseChange;
public final class WeChatDatabaseListenerApi {
 public interface Listener { void onDatabaseChanged(DatabaseChange c); }
 private Listener listener;
 public boolean isAvailable(){return true;} public void install(){} public boolean isOperational(){return true;}
 public int hookedMethodCount(){return 1;} public int hookedWrapperMutationMethodCount(){return 1;} public int hookedWrapperInsertMethodCount(){return 1;}
 public void subscribe(Listener l){listener=l;} public void emit(DatabaseChange c){if(listener==null)throw new AssertionError("Listener not installed");listener.onDatabaseChanged(c);}
}
'''

SUITE = r'''package sourcecompat;
import android.content.ContentValues;
import dev.yoo.hooks.api.contact.WeChatAccountApi;
import dev.yoo.hooks.api.message.*;
import dev.yoo.hooks.api.model.*;
import dev.yoo.hooks.api.runtime.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class MessageSourceSuite {
 static int checks;
 static final String SELF="synthetic_self", OTHER="synthetic_other", ROOM="synthetic_room@chatroom";
 static final String SOURCE="<msgsource><atuserlist><![CDATA["+SELF+","+OTHER+"]]></atuserlist></msgsource>";
 static void same(Object expected,Object actual,String label) {
  checks++; if(!Objects.equals(expected,actual))throw new AssertionError(label+": expected="+expected+" actual="+actual);
 }
 static void yes(boolean value,String label) { same(true,value,label); }
 static byte[] blob(String first,String source) { return blob(first,source.getBytes(StandardCharsets.UTF_8),new byte[0]); }
 static byte[] blob(String first,byte[] source,byte[] tail) {
  byte[] e=first.getBytes(StandardCharsets.UTF_8);
  ByteBuffer b=ByteBuffer.allocate(1+2+e.length+4+2+source.length+tail.length+1);
  b.put((byte)'{').putShort((short)e.length).put(e).putInt(0x12345678).putShort((short)source.length).put(source).put(tail).put((byte)'}');
  return b.array();
 }
 static void empty(byte[] input,String label) {
  byte[] before=input==null?null:input.clone();
  same("",MessageSourceReader.fromLvBuffer(input),label);
  yes(Arrays.equals(before,input),label+" preserves bytes");
 }
 static void reader() {
  byte[] nativeBuffer=blob("synthetic prefix",SOURCE), before=nativeBuffer.clone();
  same(SOURCE,MessageSourceReader.fromLvBuffer(nativeBuffer),"native second string");
  yes(Arrays.equals(before,nativeBuffer),"reader never mutates input");
  same(SOURCE,MessageSourceReader.read(" \n",nativeBuffer),"blank explicit source falls back");
  same("explicit",MessageSourceReader.read("explicit",nativeBuffer),"explicit source wins");
  same("explicit",MessageSourceReader.read(new StringBuilder("explicit"),new byte[0]),"textual explicit source");
  same(SOURCE,MessageSourceReader.read(0,nativeBuffer),"nontext explicit field cannot mask source");
  same("",MessageSourceReader.read(null,"<msgsource>not a native blob</msgsource>"),"nonblob rejected");
  same("",MessageSourceReader.fromLvBuffer(blob(SOURCE,"")),"do not scan first string for fake source");
  same("second",MessageSourceReader.fromLvBuffer(blob(SOURCE,"second")),"read second string only");
  same(SOURCE,MessageSourceReader.fromLvBuffer(blob("",SOURCE.getBytes(StandardCharsets.UTF_8),new byte[]{0,1,2,3})),"ignore later native fields");
  same("x}y",MessageSourceReader.fromLvBuffer(blob("","x}y")),"delimiters inside strings are payload");
  same("x".repeat(4096),MessageSourceReader.fromLvBuffer(blob("","x".repeat(4096))),"old UI 3072 was not a native length ceiling");
  same("x".repeat(Short.MAX_VALUE),MessageSourceReader.fromLvBuffer(blob("","x".repeat(Short.MAX_VALUE))),"largest positive signed length");
  same(SOURCE,MessageSourceReader.fromLvBuffer(blob("e".repeat(Short.MAX_VALUE),SOURCE)),"largest positive first length");
  empty(null,"null"); empty(new byte[0],"empty"); empty(new byte[]{'{','}'},"short header");
  byte[] bad=nativeBuffer.clone();bad[0]='[';empty(bad,"bad opening marker");
  bad=nativeBuffer.clone();bad[bad.length-1]=']';empty(bad,"bad closing marker");
  bad=blob("",SOURCE);bad[1]=(byte)0xff;bad[2]=(byte)0xff;empty(bad,"negative first length");
  bad=blob("",SOURCE);bad[7]=(byte)0x80;bad[8]=0;empty(bad,"unsigned/high-bit source length rejected");
  bad=blob("",SOURCE);bad[1]=0x7f;bad[2]=(byte)0xff;empty(bad,"first length past input");
  bad=blob("",SOURCE);ByteBuffer.wrap(bad).putShort(7,(short)(SOURCE.getBytes(StandardCharsets.UTF_8).length+1));empty(bad,"trailer cannot complete source bytes");
  bad=Arrays.copyOf(nativeBuffer,nativeBuffer.length-4);bad[bad.length-1]='}';empty(bad,"truncated source");
  empty(blob("",new byte[]{(byte)0xc3,0x28},new byte[0]),"invalid UTF8 source");
  empty(blob("","x".repeat(32768)),"over signed length maximum");
  Random random=new Random(37);
  for(int i=0;i<256;i++) {
   byte[] fuzz=new byte[2+random.nextInt(96)];random.nextBytes(fuzz);fuzz[0]='{';fuzz[fuzz.length-1]='}';
   before=fuzz.clone();MessageSourceReader.fromLvBuffer(fuzz);yes(Arrays.equals(before,fuzz),"bounded fuzz preserves input "+i);
  }
 }
 static Map<String,Object> row(Object source,byte[] buffer) {
  Map<String,Object> r=new LinkedHashMap<>();
  r.put("msgId",37L);r.put("msgSvrId",1037L);r.put("type",1);r.put("status",6);r.put("isSend",0);
  r.put("createTime",1700000000000L);r.put("talker",ROOM);r.put("content",OTHER+":\n/gpt synthetic");
  r.put("imgPath","synthetic-path");r.put("reserved","synthetic-reserved");r.put("transContent","synthetic-translation");r.put("flag",19);
  if(source!=null)r.put("msgSource",source);r.put("lvbuffer",buffer);return r;
 }
 static ContentValues values(Map<String,Object> r) {ContentValues v=new ContentValues();r.forEach(v::put);return v;}
 static void mentions(WeChatMessage message,String label) {
  same(List.of(SELF,OTHER),message.getAtUserList(),label+" preserves two-person order");
  yes(message.isAtMe(),label+" isAtMe uses same source");
  same(false,message.isNotifyAll(),label+" is not all");
 }
 static WeChatMessage only(List<WeChatMessage> messages,String label) {same(1,messages.size(),label+" row count");return messages.get(0);}
 static void history(WeChatMessageStoreApi store,WeChatDatabaseApi db,String label) {
  List<List<WeChatMessage>> results=List.of(
   store.getRecentMessages(ROOM,3),store.queryHistoryMsg(ROOM,1L,3),store.queryHistoryMsg(ROOM,1L,true,3),
   store.getMessages(ROOM,0,3),store.getMessagesByType(ROOM,1,3),store.getMessagesBefore(ROOM,2L,3),
   store.getMessagesBetween(ROOM,1L,2L,3),store.searchMessages(ROOM,"synthetic",3));
  for(int i=0;i<results.size();i++)mentions(only(results.get(i),label+i),label+i);
  for(String sql:db.queries) {yes(sql.contains("lvbuffer"),label+" includes lvbuffer");same(false,sql.contains("msgSource"),label+" does not invent msgSource column");}
  db.queries.clear();
 }
 static void storedAndEvents() {
  WeChatDatabaseApi db=new WeChatDatabaseApi();WeChatAccountApi account=new WeChatAccountApi();List<String> logs=new ArrayList<>();
  WeChatMessageStoreApi store=new WeChatMessageStoreApi(db,account,logs::add);
  byte[] buffer=blob("not source",SOURCE), before=buffer.clone();Map<String,Object> base=row(null,buffer);
  db.rows=List.of(base);mentions(store.getMessageById(37L),"stored by ID");db.queries.clear();
  history(store,db,"main history ");db.talkerTable="message_synthetic";history(store,db,"sharded history ");db.talkerTable="";
  yes(Arrays.equals(before,buffer),"store does not mutate blob");same(false,base.containsKey("msgSource"),"store does not mutate row map");
  String all="<msgsource><atuserlist>notify@all</atuserlist></msgsource>";
  db.rows=List.of(row(SOURCE,blob("",all)));mentions(store.getMessageById(37L),"explicit row source beats blob");
  WeChatDatabaseListenerApi listener=new WeChatDatabaseListenerApi();
  WeChatMessageChangeApi changes=new WeChatMessageChangeApi(listener,store,account,logs::add);
  List<WeChatMessage> events=new ArrayList<>();changes.subscribe(c->events.add(c.message));changes.install();yes(changes.isInstalled(),"real change API installed");
  // Persisted native source, with no source in this partial mutation event.
  db.rows=List.of(base);ContentValues partial=new ContentValues();partial.put("msgId",37L);
  listener.emit(new DatabaseChange(DatabaseChange.UPDATE,"message",null,partial,"msgId=?",new String[]{"37"},1L,"synthetic_update"));
  mentions(events.remove(0),"change readback source");
  // Readback without source must not erase a mutation's source or any stored field.
  Map<String,Object> noSource=row(null,null);db.rows=List.of(noSource);WeChatMessage expected=store.getMessageById(37L);
  ContentValues enriched=new ContentValues();enriched.put("msgId",37L);enriched.put("msgSource",SOURCE);enriched.put("content","must not replace stored content");enriched.put("status",99);
  listener.emit(new DatabaseChange(DatabaseChange.UPDATE,"message_synthetic",null,enriched,"msgId=?",new String[]{"37"},1L,"synthetic_update"));
  WeChatMessage resolved=events.remove(0);mentions(resolved,"event fills blank readback source");
  same(expected.msgId,resolved.msgId,"stored id");same(expected.msgSvrId,resolved.msgSvrId,"stored svrid");same(expected.type,resolved.type,"stored type");
  same(expected.status,resolved.status,"stored status");same(expected.isSend,resolved.isSend,"stored direction");same(expected.createTime,resolved.createTime,"stored time");
  same(expected.talker,resolved.talker,"stored talker");same(expected.content,resolved.content,"stored content");same(expected.imagePath,resolved.imagePath,"stored image path");
  same(expected.reserved,resolved.reserved,"stored reserved");same(expected.translatedContent,resolved.translatedContent,"stored translation");same(expected.flag,resolved.flag,"stored flag");same(expected.selfWxId,resolved.selfWxId,"stored account");
  same("must not replace stored content",enriched.get("content"),"mutation input unchanged");
  // Native buffer in the mutation fills the same missing readback source.
  ContentValues blobEvent=new ContentValues();blobEvent.put("msgId",37L);blobEvent.put("lvbuffer",buffer);
  listener.emit(new DatabaseChange(DatabaseChange.UPDATE,"message",null,blobEvent,null,null,1L,"synthetic_update"));mentions(events.remove(0),"event blob fills blank readback source");
  // Already-known source, including content/reserved fallback, remains authoritative.
  db.rows=List.of(row(all,buffer));listener.emit(new DatabaseChange(DatabaseChange.UPDATE,"message",null,enriched,null,null,1L,"synthetic_update"));
  resolved=events.remove(0);same(List.of("notify@all"),resolved.getAtUserList(),"stored explicit source not overwritten");yes(resolved.isNotifyAll(),"stored all classification");same(false,resolved.isAtMe(),"all is not at-me");
  Map<String,Object> reserved=row(null,null);reserved.put("reserved",all);db.rows=List.of(reserved);
  listener.emit(new DatabaseChange(DatabaseChange.UPDATE,"message",null,enriched,null,null,1L,"synthetic_update"));same(List.of("notify@all"),events.remove(0).getAtUserList(),"stored fallback source not overwritten");
  // No stored row: the actual fallback constructor reads the native buffer too.
  db.rows=List.of();ContentValues fallback=values(base);listener.emit(new DatabaseChange(DatabaseChange.INSERT,"message",null,fallback,null,null,37L,"synthetic_insert"));
  mentions(events.remove(0),"change fallback native blob");yes(Arrays.equals(before,buffer),"change paths preserve blob");same(false,fallback.containsKey("msgSource"),"change does not write msgSource");
  listener.emit(new DatabaseChange(DatabaseChange.INSERT,"not_a_message_table",null,fallback,null,null,37L,"synthetic_insert"));same(0,events.size(),"unrelated table untouched");
  for(String log:logs){same(false,log.contains(SOURCE),"no source XML in logs");same(false,log.contains(SELF),"no mention IDs in logs");}
 }
 static int strictHistoryCases;
 static final long HISTORY_TIME=1700000000000L;
 static final int HISTORY_ROWS=10050;
 static List<Long> expectedIds(int first,int last,boolean ascending,int count) {
  List<Long> ids=new ArrayList<>();
  for (long id=ascending?first:last;id>=first && id<=last && ids.size()<count;id+=ascending?1:-1) ids.add(id);
  return ids;
 }
 static List<Long> checkHistory(List<WeChatMessage> actual,List<Long> expected,WeChatDatabaseApi db,int queryStart,String label) {
  strictHistoryCases++;
  same(expected.size(),actual.size(),label+" row count");
  List<Long> ids=new ArrayList<>();
  for (int i=0;i<actual.size();i++) {
   WeChatMessage message=actual.get(i);ids.add(message.msgId);
   same(expected.get(i),message.msgId,label+" id at index "+i);
   same(ROOM,message.talker,label+" excludes other talker at index "+i);
  }
  if (!actual.isEmpty()) {
   same(SOURCE,actual.get(0).getMsgSource(),label+" first row source from lvbuffer");
   same(SOURCE,actual.get(actual.size()-1).getMsgSource(),label+" last row source from lvbuffer");
  }
  for (String sql:db.queries.subList(queryStart,db.queries.size())) {
   yes(sql.contains("lvbuffer") || sql.startsWith("SELECT * "),label+" selects lvbuffer or all stable columns");
   same(false,sql.contains("msgSource"),label+" never selects nonexistent msgSource");
  }
  same(List.of(),db.strictErrors,label+" no unknown fixture SQL was swallowed");
  return ids;
 }
 static List<Long> four(WeChatMessageStoreApi store,WeChatDatabaseApi db,long start,boolean ascending,int count,
                        List<Long> expected,String label) {
  int before=db.queries.size();
  return checkHistory(store.queryHistoryMsg(ROOM,start,ascending,count),expected,db,before,label);
 }
 static List<List<Long>> strictHistoryPaths(WeChatMessageStoreApi store,WeChatDatabaseApi db,String label) {
  List<List<Long>> observed=new ArrayList<>();
  // Each timestamp is shared by three IDs. Input is shuffled, so msgId tie order is observable.
  observed.add(four(store,db,0L,true,4,expectedIds(1,4,true,4),label+" zero start ASC"));
  observed.add(four(store,db,0L,false,4,expectedIds(HISTORY_ROWS-3,HISTORY_ROWS,false,4),label+" zero start DESC"));
  observed.add(four(store,db,-1L,true,4,expectedIds(1,4,true,4),label+" negative start has no lower bound"));
  observed.add(four(store,db,HISTORY_TIME+1L,true,4,expectedIds(7,10,true,4),label+" positive start exclusive ASC"));
  observed.add(four(store,db,HISTORY_TIME+1L,false,4,expectedIds(HISTORY_ROWS-3,HISTORY_ROWS,false,4),label+" DESC changes ordering not lower bound"));
  observed.add(four(store,db,HISTORY_TIME+1L,true,3,expectedIds(7,9,true,3),label+" same-time msgId ASC tie"));
  observed.add(four(store,db,0L,false,3,expectedIds(HISTORY_ROWS-2,HISTORY_ROWS,false,3),label+" same-time msgId DESC tie"));
  long lastTime=HISTORY_TIME+(HISTORY_ROWS-1)/3;
  observed.add(four(store,db,lastTime,true,50,List.of(),label+" exact last timestamp excluded ASC"));
  observed.add(four(store,db,lastTime,false,50,List.of(),label+" exact last timestamp excluded DESC"));
  observed.add(four(store,db,lastTime-1L,true,10,expectedIds(HISTORY_ROWS-2,HISTORY_ROWS,true,10),label+" lower-bound final group ASC"));
  observed.add(four(store,db,lastTime-1L,false,10,expectedIds(HISTORY_ROWS-2,HISTORY_ROWS,false,10),label+" lower-bound final group DESC"));
  observed.add(four(store,db,HISTORY_TIME+1L,true,8000,expectedIds(7,8006,true,8000),label+" 8000 rows not legacy 200 ASC"));
  observed.add(four(store,db,HISTORY_TIME+1L,false,8000,expectedIds(HISTORY_ROWS-7999,HISTORY_ROWS,false,8000),label+" 8000 rows not legacy 200 DESC"));
  observed.add(four(store,db,0L,true,12000,expectedIds(1,10000,true,10000),label+" cap10000 ASC"));
  observed.add(four(store,db,0L,false,Integer.MAX_VALUE,expectedIds(HISTORY_ROWS-9999,HISTORY_ROWS,false,10000),label+" cap10000 DESC"));
  for (int invalid:new int[]{0,-1,Integer.MIN_VALUE}) for (boolean asc:new boolean[]{true,false}) {
   int before=db.queries.size();
   observed.add(four(store,db,HISTORY_TIME+1L,asc,invalid,List.of(),label+" invalid count "+invalid+" ASC="+asc));
   same(before,db.queries.size(),label+" invalid count does not execute SQL");
  }
  for (String emptyTalker:new String[]{"",null}) for (boolean asc:new boolean[]{true,false}) {
   int before=db.queries.size();
   same(List.of(),store.queryHistoryMsg(emptyTalker,0L,asc,8000),label+" empty talker returns empty");
   same(before,db.queries.size(),label+" empty talker does not execute SQL");strictHistoryCases++;
  }
  // The old overload still chooses recent DESC for zero time, ASC after a positive time, cap200.
  int before=db.queries.size();
  observed.add(checkHistory(store.queryHistoryMsg(ROOM,0L,8000),expectedIds(HISTORY_ROWS-199,HISTORY_ROWS,false,200),db,before,label+" legacy three recent cap200"));
  before=db.queries.size();
  observed.add(checkHistory(store.queryHistoryMsg(ROOM,HISTORY_TIME+1L,8000),expectedIds(7,206,true,200),db,before,label+" legacy three positive ASC cap200"));
  before=db.queries.size();
  observed.add(checkHistory(store.queryHistoryMsg(ROOM,0L,0),List.of((long)HISTORY_ROWS),db,before,label+" legacy zero count still clamps to one recent"));
  before=db.queries.size();
  observed.add(checkHistory(store.queryHistoryMsg(ROOM,HISTORY_TIME+1L,0),List.of(7L),db,before,label+" legacy zero count still clamps to one after"));
  before=db.queries.size();
  observed.add(checkHistory(store.queryHistoryMsg(ROOM,-1L,8000),expectedIds(HISTORY_ROWS-199,HISTORY_ROWS,false,200),db,before,label+" legacy negative start still recent"));
  // Exercise the other allowed grammar components instead of silently ignoring them in the boundary.
  before=db.queries.size();
  observed.add(checkHistory(store.getMessages(ROOM,1,4),expectedIds(HISTORY_ROWS-7,HISTORY_ROWS-4,false,4),db,before,label+" LIMIT OFFSET applied"));
  before=db.queries.size();
  observed.add(checkHistory(store.getMessagesByType(ROOM,3,3),List.of(10048L,10044L,10040L),db,before,label+" type filter applied before limit"));
  before=db.queries.size();
  observed.add(checkHistory(store.getMessagesBefore(ROOM,HISTORY_TIME+1L,50),List.of(3L,2L,1L),db,before,label+" strict upper bound"));
  before=db.queries.size();
  observed.add(checkHistory(store.getMessagesBetween(ROOM,HISTORY_TIME+1L,HISTORY_TIME+2L,50),expectedIds(4,9,true,6),db,before,label+" inclusive time bounds"));
  before=db.queries.size();
  observed.add(checkHistory(store.searchMessages(ROOM,"needle",3),List.of(10050L,10045L,10040L),db,before,label+" content LIKE filter"));
  before=db.queries.size();
  observed.add(checkHistory(List.of(store.getMessageById(37L)),List.of(37L),db,before,label+" msgId equality"));
  before=db.queries.size();
  observed.add(checkHistory(List.of(store.getMessageBySvrId(ROOM,100037L)),List.of(37L),db,before,label+" msgSvrId equality"));
  return observed;
 }
 static void strictHistoryQueries() {
  WeChatDatabaseApi db=new WeChatDatabaseApi();db.strictQuery=true;
  List<String> logs=new ArrayList<>();WeChatMessageStoreApi store=new WeChatMessageStoreApi(db,new WeChatAccountApi(),logs::add);
  List<Map<String,Object>> roomRows=new ArrayList<>();byte[] sourceBlob=blob("synthetic history prefix",SOURCE), originalBlob=sourceBlob.clone();
  for (int id=1;id<=HISTORY_ROWS;id++) {
   Map<String,Object> item=row(null,sourceBlob);
   item.put("msgId",(long)id);item.put("msgSvrId",100000L+id);item.put("createTime",HISTORY_TIME+(id-1)/3);
   item.put("type",id%4==0?3:1);item.put("content",id%5==0?"synthetic needle":"synthetic haystack");roomRows.add(item);
  }
  List<Map<String,Object>> mainRows=new ArrayList<>(roomRows);
  for (int i=0;i<12;i++) {
   Map<String,Object> foreign=row(null,sourceBlob);foreign.put("talker","synthetic_other_room@chatroom");
   foreign.put("msgId",50000L+i);foreign.put("msgSvrId",150000L+i);
   foreign.put("createTime",i%2==0?HISTORY_TIME-100L:HISTORY_TIME+100000L);mainRows.add(foreign);
  }
  List<Map<String,Object>> shardRows=new ArrayList<>(roomRows);
  Collections.shuffle(mainRows,new Random(39));Collections.shuffle(shardRows,new Random(40));
  db.tableRows.put("message",mainRows);db.tableRows.put("message_synthetic",shardRows);
  List<Long> mainOrder=new ArrayList<>(),shardOrder=new ArrayList<>();
  for (Map<String,Object> item:mainRows) mainOrder.add(((Number)item.get("msgId")).longValue());
  for (Map<String,Object> item:shardRows) shardOrder.add(((Number)item.get("msgId")).longValue());
  int first= strictHistoryCases;
  List<List<Long>> mainResults=strictHistoryPaths(store,db,"main");
  int perPath=strictHistoryCases-first;same(37,perPath,"all main-table strict history cases ran");
  db.talkerTable="message_synthetic";
  List<List<Long>> shardResults=strictHistoryPaths(store,db,"shard");
  same(perPath,strictHistoryCases-first-perPath,"main/shard run identical case counts");
  same(74,strictHistoryCases,"all strict history cases ran");
  same(mainResults.size(),shardResults.size(),"main/shard result vector count");
  for (int i=0;i<mainResults.size();i++) yes(mainResults.get(i).equals(shardResults.get(i)),"main/shard exact IDs same for case "+i);
  for (int i=0;i<mainRows.size();i++) same(mainOrder.get(i),((Number)mainRows.get(i).get("msgId")).longValue(),"strict SQL does not reorder main inputs");
  for (int i=0;i<shardRows.size();i++) same(shardOrder.get(i),((Number)shardRows.get(i).get("msgId")).longValue(),"strict SQL does not reorder shard inputs");
  yes(Arrays.equals(originalBlob,sourceBlob),"strict history does not modify shared native blob");
  same(List.of(),db.strictErrors,"all finite strict SQL executed rather than silently dropped");
  same(db.queries.size(),db.strictExecutions,"every strict SELECT was executed");
  same(db.queries.size(),db.queryArgs.size(),"bound SQL arguments recorded per execution");
  for (List<String> values:db.queryArgs) for (String value:values) same(false,value.equals("12000") || value.equals(Integer.toString(Integer.MAX_VALUE)),"API caps requested limit before SQL");
  System.out.println("STRICT_HISTORY_CASES="+strictHistoryCases+"; target_rows="+HISTORY_ROWS+"; distractor_rows=12; main_and_shard=true; executed_selects="+db.strictExecutions);
 }
 public static void main(String[] args) {reader();storedAndEvents();strictHistoryQueries();System.out.println("Message source compatibility PASS: checks="+checks+"; real helper/store/change/model, synthetic boundaries only");}
}
'''


def main():
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable'))
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = (cached('org.jetbrains.kotlin', artifact, version, False)
               or cached('org.jetbrains.kotlin', artifact, required=False))
        if jar:
            compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar:
            compiler.append(jar)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', version)]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    ui = UI_SOURCE.read_text(encoding='utf-8')
    assert 'return MessageSourceReader.fromLvBuffer(buffer)' in ui, 'UI must delegate its buffer read'
    assert 'readLvBufferLength' not in ui, 'Remove the duplicated UI binary parser'
    source_files = JAVA_PRODUCTION + KOTLIN_PRODUCTION + [UI_SOURCE]
    hashes = {str(p.relative_to(ROOT)): hashlib.sha256(p.read_bytes()).hexdigest() for p in source_files}
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    print('Real message helper/store/change/model; only synthetic rows, blobs, account IDs and listener events. '
          'No Gradle/network/WeChat/user plugins or configuration.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-message-source-') as temporary:
        temporary = Path(temporary)
        classes = temporary / 'classes'
        classes.mkdir()
        foundation = []
        for name, text in BOUNDARIES.items():
            path = temporary / 'fixtures' / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8')
            foundation.append(path)
        listener = temporary / 'fixtures/dev/yoo/hooks/api/runtime/WeChatDatabaseListenerApi.java'
        listener.write_text(LISTENER, encoding='utf-8')
        suite = temporary / 'fixtures/sourcecompat/MessageSourceSuite.java'
        suite.parent.mkdir(parents=True, exist_ok=True)
        suite.write_text(SUITE, encoding='utf-8')
        cp = os.pathsep.join(map(str, [classes] + runtime))
        options = ['--release', '17', '-encoding', 'UTF-8', '-cp', cp, '-d', str(classes)]
        subprocess.run(javac + options + list(map(str, foundation + JAVA_PRODUCTION[:2])), cwd=ROOT, check=True, timeout=60)
        subprocess.run(java + ['-Xmx384m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                               '-jvm-target', '17', '-classpath', cp, '-d', str(classes)]
                       + list(map(str, KOTLIN_PRODUCTION)), cwd=ROOT, check=True, timeout=90)
        subprocess.run(javac + options + list(map(str, [listener] + JAVA_PRODUCTION[2:] + [suite])),
                       cwd=ROOT, check=True, timeout=60)
        subprocess.run(java + ['-Xmx256m', '-cp', cp, 'sourcecompat.MessageSourceSuite'],
                       cwd=ROOT, check=True, timeout=45)
    for relative, expected in hashes.items():
        assert hashlib.sha256((ROOT / relative).read_bytes()).hexdigest() == expected, 'Source changed during tests: ' + relative
        print('source_sha256=' + expected + ' ' + relative)
    print('Boundary: no real SQLite persistence, native class loading, ART, avatar/CDN, or device acceptance tested.')


if __name__ == '__main__':
    main()
