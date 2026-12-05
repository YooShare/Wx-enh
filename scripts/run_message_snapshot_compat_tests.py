#!/usr/bin/env python3
"""Replay the observed stale callback/richer same-row lvbuffer relation, not user data.

Compile the actual capture dispatcher, Store, Reader, model, ScriptMessageBean and
Code40 JNI. Only rows, loaded-plugin maps and logging/locking are synthetic. No
Gradle, network, WeChat, installed plugins/config or callback replay is performed.
"""
from pathlib import Path
import os, shlex, subprocess, tempfile, hashlib, argparse
from run_message_source_compat_tests import BOUNDARIES
from run_script_callback_error_tests import kotlin_dependencies, member
from run_mutable_array_compat_tests import PRODUCTION, ANDROID_CLASS_DEFINER
from run_shengtu_bot_compat_tests import EVENTS, OBSERVED

ROOT = Path(__file__).resolve().parents[1]
RUNTIME = ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt'
BASE = ROOT / 'app/src/main/java/dev/yoo'
APIS = '''package dev.yoo.hooks.api.core
import dev.yoo.hooks.api.message.WeChatMessageStoreApi
object WeChatApis {
 @JvmField var fixtureStore: WeChatMessageStoreApi? = null
 @JvmStatic fun messageStore(): WeChatMessageStoreApi? = fixtureStore
}
'''
HOST = '''package snapshotcompat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.items.script.ScriptMessageBean
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter as Interpreter
class Plugin(val id: String, val name: String = "synthetic", val dir: java.io.File = java.io.File("."))
class LoadedPlugin(val plugin: Plugin, val interpreter: Interpreter, val hasHandleMsgCallback: Boolean)
class FixtureBridge { fun log(name: String, dir: java.io.File, text: String) { error("Unexpected callback error: $text") } }
object Capture {
 private const val TAG = "synthetic"
 private val loadedPlugins = ConcurrentHashMap<String,LoadedPlugin>()
 private val bridge: FixtureBridge? = FixtureBridge()
 private inline fun <T> withInterpreterLock(interpreter: Interpreter, action: () -> T): T = synchronized(interpreter) { action() }
 @JvmStatic fun add(id: String, interpreter: Interpreter) {
  loadedPlugins[id] = LoadedPlugin(Plugin(id),interpreter,"onHandleMsg" in interpreter.methods())
 }
 @JvmStatic fun clear() { loadedPlugins.clear() }
 @JvmStatic fun remove(id: String) { loadedPlugins.remove(id) }
 @JvmStatic fun capture(bean: ScriptMessageBean): Runnable? = captureHandleMsgDispatch(bean)
 @JvmStatic fun hasHandleMsgCallbacks(): Boolean = loadedPlugins.values.any { it.hasHandleMsgCallback }
'''
SUITE = r'''package snapshotcompat;
import java.util.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.*;
import dev.yoo.hooks.api.core.WeChatApis;
import dev.yoo.hooks.api.message.*;
import dev.yoo.hooks.api.model.WeChatMessage;
import dev.yoo.hooks.api.contact.WeChatAccountApi;
import dev.yoo.hooks.api.runtime.WeChatDatabaseApi;
import dev.yoo.hooks.items.script.ScriptMessageBean;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import me.yun.bsh.rust.BshEngine;
public final class SnapshotSuite {
 static int checks, cases;
 static final String ROOM="synthetic_room@chatroom",OTHER="synthetic_other",SELF="synthetic_self",NEXT_SELF="synthetic_next_self";
 static final String INCOMPLETE="<msgsource><membercount>2</membercount></msgsource>";
 static String source(String users){return "<msgsource><atuserlist><![CDATA["+users+"]]></atuserlist></msgsource>";}
 static void yes(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
 static void same(Object a,Object b,String label){yes(Objects.equals(a,b),label+" expected="+a+" actual="+b);}
 static byte[] blob(String source){byte[] g=source.getBytes(StandardCharsets.UTF_8);return ByteBuffer.allocate(10+g.length).put((byte)'{').putShort((short)0).putInt(7).putShort((short)g.length).put(g).put((byte)'}').array();}
 static Map<String,Object> row(WeChatMessage m,String rawSource){
  Map<String,Object> r=new LinkedHashMap<>();
  r.put("msgId",m.msgId);r.put("msgSvrId",m.msgSvrId+100);r.put("type",m.type);r.put("status",99);r.put("isSend",m.isSend);
  r.put("createTime",m.createTime);r.put("talker",m.talker);r.put("content",m.content);r.put("imgPath","changed-image");
  r.put("reserved","changed-reserved");r.put("transContent","changed-translation");r.put("flag",99);r.put("lvbuffer",blob(rawSource));
  return r;
 }
 static WeChatMessage message(String src,int send,String content,int type,String room,long id){
  return new WeChatMessage(id,0L,type,6,send,1900000000000L,room,content,"original-image","original-reserved","original-translation",19,src,SELF);
 }
 public static final class Sink {
  public final List<ScriptMessageBean> beans=new ArrayList<>(); public String callbackThread;
  public void record(Object bean){beans.add((ScriptMessageBean)bean);callbackThread=Thread.currentThread().getName();}
 }
 static final class Session implements AutoCloseable {
  final WeChatDatabaseApi db=new WeChatDatabaseApi(); final WeChatAccountApi account=new WeChatAccountApi(); final WeChatMessageStoreApi store;
  final RustScriptInterpreter engine=new RustScriptInterpreter(); final Sink sink=new Sink(); final List<String> logs=new ArrayList<>();
  Session() {
   Capture.clear();db.strictQuery=true;store=new WeChatMessageStoreApi(db,account,logs::add);
   WeChatApis.fixtureStore=store;engine.addClassLoader(SnapshotSuite.class.getClassLoader());engine.set("sink",sink);
   engine.eval("void onHandleMsg(Object msg) { sink.record(msg); }");Capture.add("a",engine);
  }
  void dispatch(ScriptMessageBean bean) throws Exception {
   int before=db.queries.size();Runnable r=Capture.capture(bean);yes(r!=null,"real inventory subscribes callback");
   same(before,db.queries.size(),"capture/DB hook caller performs no source queries");
   runCaptured(r);
   }
   void runCaptured(Runnable r) throws Exception {
    ExecutorService worker=Executors.newSingleThreadExecutor(x->new Thread(x,"synthetic-message-worker"));
   try{worker.submit(r).get(15,TimeUnit.SECONDS);}finally{worker.shutdownNow();yes(worker.awaitTermination(3,TimeUnit.SECONDS),"worker finished");}
   same(List.of(),db.strictErrors,"no swallowed SQL fixture errors");
  }
  public void close(){Capture.clear();WeChatApis.fixtureStore=null;engine.close();}
 }
 static void preserved(WeChatMessage a,WeChatMessage b){
  same(a.msgId,b.msgId,"id preserved");same(a.msgSvrId,b.msgSvrId,"svrid snapshot preserved");same(a.type,b.type,"type preserved");
  same(a.status,b.status,"status snapshot preserved");same(a.isSend,b.isSend,"direction preserved");same(a.createTime,b.createTime,"time preserved");
  same(a.talker,b.talker,"talker preserved");same(a.content,b.content,"body preserved");same(a.imagePath,b.imagePath,"image preserved");
  same(a.reserved,b.reserved,"reserved preserved");same(a.translatedContent,b.translatedContent,"translation preserved");same(a.flag,b.flag,"flag preserved");same(a.selfWxId,b.selfWxId,"account snapshot preserved");
 }
 static void observedRelation() throws Exception {
  cases++;
  try(Session s=new Session()){
   WeChatMessage initial=message(INCOMPLETE,1,"/gpt synthetic @member\u2005",1,ROOM,777);
   ScriptMessageBean original=new ScriptMessageBean(initial);
   same(List.of(),original.getAtUserList(),"precondition: real initial bean lacks list despite XML source");
   s.db.rows=List.of(row(initial,INCOMPLETE));
    Runnable captured=Capture.capture(original);
    same(0,s.db.queries.size(),"capture sees incomplete data but performs no query");
    // Independently change storage AFTER capture, BEFORE the exact production Runnable runs.
    Map<String,Object> r=row(initial,source(OTHER));
    Map<String,Object> distractor=row(initial,source(SELF));distractor.put("talker","synthetic_other_room@chatroom");
    s.db.rows=List.of(distractor,r);
   same(List.of(OTHER),WeChatMessage.parseAtUserList(MessageSourceReader.fromLvBuffer((byte[])r.get("lvbuffer"))),"precondition: same-row RAW contains member");
   byte[] before=((byte[])r.get("lvbuffer")).clone();s.runCaptured(captured);
   same(1,s.sink.beans.size(),"single callback, never replayed after enrichment");
   ScriptMessageBean delivered=s.sink.beans.get(0);
   same(List.of(OTHER),delivered.getAtUserList(),"observed outgoing stale snapshot must be enriched before script callback");
   same(source(OTHER),delivered.getMsgSource(),"source getter and at getter agree");
   preserved(initial,(WeChatMessage)delivered.getStoredMessage());
   same(INCOMPLETE,original.getMsgSource(),"original snapshot object immutable");
   same(List.of(),original.getAtUserList(),"original compatibility fields not mutated");
   same("synthetic-message-worker",s.sink.callbackThread,"DB/source preparation remains on dispatch worker");
   same(1,s.db.queries.size(),"at most one bound same-row read, no retries or history enumeration");
   yes(s.db.queries.get(0).contains("msgId=?")&&s.db.queries.get(0).contains("talker=?")&&s.db.queries.get(0).contains("LIMIT 1"),"single row and conversation bound");
   same(List.of("777",ROOM),s.db.queryArgs.get(0),"values bound not interpolated");
   yes(Arrays.equals(before,(byte[])r.get("lvbuffer")),"raw bytes not modified");
   yes(s.logs.stream().noneMatch(x->x.contains(OTHER)||x.contains(ROOM)||x.contains("<msgsource>")),"no source or identity log added");
  }
 }
 static void eligibilityAndRejection() throws Exception {
  String atAll="<msgsource><atall>1</atall></msgsource>";
  String announcement="<msgsource><announcement>announcement@all</announcement></msgsource>";
  for(String known:List.of(source(OTHER),source("notify@all"),atAll,announcement,source(""),"<msgsource><atuserlist/></msgsource>","{.msgsource.atuserlist=}")){
   cases++;try(Session s=new Session()){
    WeChatMessage m=message(known,1,"@member\u2005 /gpt",1,ROOM,777);s.db.rows=List.of(row(m,source(SELF)));s.dispatch(new ScriptMessageBean(m));
    same(0,s.db.queries.size(),"known list/all/announcement does not query or replace");
    same(known,s.sink.beans.get(0).getMsgSource(),"known source unchanged");
   }
  }
  for(WeChatMessage m:List.of(message(INCOMPLETE,1,"plain text",1,ROOM,777),message(INCOMPLETE,1,"@name",1,"synthetic_friend",777),
    message(INCOMPLETE,1,"@name",1,ROOM,0),message(INCOMPLETE,1,"@name",3,ROOM,777))){
   cases++;try(Session s=new Session()){
    s.db.rows=List.of(row(m,source(OTHER)));ScriptMessageBean bean=new ScriptMessageBean(m);s.dispatch(bean);
    same(0,s.db.queries.size(),"no query without group/mention marker/stable ID/text-app scope");same(bean,s.sink.beans.get(0),"ineligible bean identity kept");
   }
  }
  for(String bad:List.of("no_row","content","time","type","direction","server_id","malformed","empty","manual_text","unavailable")){
   cases++;try(Session s=new Session()){
    WeChatMessage m=message(INCOMPLETE,1,"/gpt @member\u2005",1,ROOM,777);
    if(bad.equals("server_id"))m=new WeChatMessage(777,10,1,6,1,m.createTime,ROOM,m.content,"img","reserved","translated",19,INCOMPLETE,SELF);
    Map<String,Object> r=row(m,source(OTHER));
    switch(bad){case "no_row"->{} case "content"->r.put("content","unrelated @member\u2005");case "time"->r.put("createTime",m.createTime+1);
      case "type"->r.put("type",49);case "direction"->r.put("isSend",0);case "server_id"->r.put("msgSvrId",11L);
      case "malformed"->r.put("lvbuffer",new byte[]{123,125});case "empty","manual_text"->r.put("lvbuffer",blob(INCOMPLETE));case "unavailable"->WeChatApis.fixtureStore=null;}
    s.db.rows=bad.equals("no_row")?List.of():List.of(r);ScriptMessageBean bean=new ScriptMessageBean(m);s.dispatch(bean);
    same(bean,s.sink.beans.get(0),"incomplete/mismatched/unavailable source retains original: "+bad);
    same(List.of(),s.sink.beans.get(0).getAtUserList(),"typed @ never fabricates membership: "+bad);
    yes(s.db.queries.size()<=1,"single attempt only on negative path");
   }
  }
 }
 static void scopeAndTargets() throws Exception {
  cases++;try(Session s=new Session()){
   WeChatMessage m=message(INCOMPLETE,0,OTHER+":\n@me\u2005 /gpt",1,ROOM,777);s.db.rows=List.of(row(m,source(SELF)));
   ScriptMessageBean original=new ScriptMessageBean(m);s.dispatch(original);
   same(original,s.sink.beans.get(0),"incoming callback is unchanged, even if source could be enriched");
   same(0,s.db.queries.size(),"working incoming/Bot path does no new source query");
   same(SELF,s.sink.beans.get(0).getSelfWxId(),"incoming self snapshot unchanged");
  }
  cases++;try(Session s=new Session()){
   WeChatMessage m=message(INCOMPLETE,1,"<msg><appmsg><title>/gpt @member\u2005</title><type>57</type></appmsg></msg>",49,ROOM,777);
   s.db.talkerTable="message_synthetic";s.db.tableRows.put("message_synthetic",List.of(row(m,source(OTHER))));
   s.dispatch(new ScriptMessageBean(m));same(List.of(OTHER),s.sink.beans.get(0).getAtUserList(),"quote/app source fallback uses actual shard");
   yes(s.db.queries.get(0).contains("`message_synthetic`"),"actual talker table used");
  }
  cases++;try(Session s=new Session()){
   WeChatMessage m=message(INCOMPLETE,1,"/gpt @member\u2005",1,ROOM,777);s.db.rows=List.of(row(m,source(OTHER)));
   ScriptMessageBean bean=new ScriptMessageBean(m);Runnable captured=Capture.capture(bean);Capture.remove("a");captured.run();
   same(0,s.db.queries.size(),"removed targets cause no preparation reads");same(0,s.sink.beans.size(),"removed target not invoked");
   Capture.add("a",s.engine);captured.run();same(0,s.sink.beans.size(),"old captured event cannot transfer to reloaded instance");
   Runnable fresh=Capture.capture(bean);
   Capture.add("b",s.engine);fresh.run();same(1,s.sink.beans.size(),"late plugin not part of captured targets");
   int before=s.db.queries.size();Runnable both=Capture.capture(bean);both.run();
   same(before+1,s.db.queries.size(),"all captured plugins share one source preparation read");
   same(3,s.sink.beans.size(),"each of two captured plugins invoked once");
   yes(s.sink.beans.get(1)==s.sink.beans.get(2),"both plugins receive same enriched snapshot");
  }
 }
 static void accountTablesAndCandidates() throws Exception {
  for(String mode:List.of("missing_self","mismatched_self","changed_self")) {
   cases++;try(Session s=new Session()) {
    WeChatMessage m=message(INCOMPLETE,1,"/gpt @member\u2005",1,ROOM,777);
    if(mode.equals("missing_self"))m=new WeChatMessage(m.msgId,m.msgSvrId,m.type,m.status,m.isSend,m.createTime,m.talker,m.content,m.imagePath,m.reserved,m.translatedContent,m.flag,m.msgSource,"");
    if(mode.equals("mismatched_self"))s.account.self=NEXT_SELF;
    if(mode.equals("changed_self"))s.account.nextSelf=NEXT_SELF;
    s.db.rows=List.of(row(m,source(OTHER)));ScriptMessageBean bean=new ScriptMessageBean(m);s.dispatch(bean);
    same(bean,s.sink.beans.get(0),"account uncertainty retains original: "+mode);
    same(mode.equals("changed_self")?1:0,s.db.queries.size(),"account guard bounds query: "+mode);
   }
  }
  for(String mode:List.of("unsafe_table","mapped_no_row","query_failure","missing_blob","text_blob","bad_utf8","wrong_id","wrong_talker","missing_time","missing_content")) {
   cases++;try(Session s=new Session()) {
    WeChatMessage m=message(INCOMPLETE,1,"/gpt @member\u2005",1,ROOM,777);Map<String,Object> r=row(m,source(OTHER));
    switch(mode) {
     case "unsafe_table"->s.db.talkerTable="message`;invalid";
     case "mapped_no_row"->{s.db.talkerTable="message_synthetic";s.db.tableRows.put("message_synthetic",List.of());}
     case "query_failure"->s.db.failQuery=true;
     case "missing_blob"->r.remove("lvbuffer");case "text_blob"->r.put("lvbuffer",source(OTHER));
     case "bad_utf8"->{byte[] b=blob("xx");b[9]=(byte)0xc3;b[10]=(byte)0x28;r.put("lvbuffer",b);}
     case "wrong_id"->r.put("msgId",778L);case "wrong_talker"->r.put("talker","synthetic_wrong@chatroom");
     case "missing_time"->r.remove("createTime");case "missing_content"->r.remove("content");
    }
    s.db.rows=List.of(r);ScriptMessageBean bean=new ScriptMessageBean(m);s.dispatch(bean);
    same(bean,s.sink.beans.get(0),"invalid row/table/read retains original: "+mode);
    same(mode.equals("unsafe_table")?0:1,s.db.queries.size(),"no scan/retry for negative read: "+mode);
    if(mode.equals("query_failure"))same(List.of("[WeChatMessageStoreApi] 消息查询失败: synthetic_query_failure"),s.logs,"query error not mistaken for successful source");
   }
  }
  for(String raw:List.of(source(OTHER+","+SELF),source("notify@all"),source("announcement@all"))) {
   cases++;try(Session s=new Session()) {
    WeChatMessage m=message(INCOMPLETE,1,"/gpt ＠member\u2005",1,ROOM,777);s.db.rows=List.of(row(m,raw));s.dispatch(new ScriptMessageBean(m));
    same(raw,s.sink.beans.get(0).getMsgSource(),"one complete source selected without union");
    same(WeChatMessage.parseAtUserList(raw),s.sink.beans.get(0).getAtUserList(),"candidate order/all identity preserved");
    same(raw,s.sink.beans.get(0).msgSource,"public compatibility field agrees with getter");
    preserved(m,(WeChatMessage)s.sink.beans.get(0).getStoredMessage());
   }
  }
 }
 public static void main(String[] args)throws Exception{
  BshEngine.setLibraryLoader(()->System.load(args[0]));observedRelation();eligibilityAndRejection();scopeAndTargets();accountTablesAndCandidates();
  System.out.println("PASS message snapshot source; cases="+cases+" checks="+checks+"; actual dispatcher/store/model/bean/JNI, one callback per captured live target");
 }
}'''


def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--native-library',required=True,help='Existing host-compatible JNI library; never rebuilt')
    args=ap.parse_args()
    native=Path(args.native_library).resolve(strict=True)
    text=RUNTIME.read_text()
    declarations=['fun captureHandleMsgDispatch(msgInfoBean: ScriptMessageBean): Runnable?']
    if 'private fun prepareHandleMsgSnapshot(' in text:
        declarations.append('private fun prepareHandleMsgSnapshot(msgInfoBean: ScriptMessageBean): ScriptMessageBean')
    host=HOST+'\n'.join(member(text,d) for d in declarations)+'\n}\n'
    comp,libs=kotlin_dependencies();java=shlex.split(os.environ.get('JAVA','java'));javac=shlex.split(os.environ.get('JAVAC','javac'))
    prod=[ROOT/n for n in PRODUCTION]+sorted((BASE/'hooks/items/script/engine/preprocess').glob('*.java'))+[ANDROID_CLASS_DEFINER,ROOT/'app/src/main/java/me/hd/wauxv/data/bean/MsgInfoBean.java']
    store=BASE/'hooks/api/message/WeChatMessageStoreApi.java';reader=store.parent/'MessageSourceReader.java'
    model=BASE/'hooks/api/model'
    checked=prod+[RUNTIME,store,reader,model/'WeChatMessage.kt',BASE/'hooks/items/script/ScriptMessageBean.kt']
    hashes={str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in checked+[native]}
    print('Synthetic same-ID snapshot/RAW relation; actual production capture + Store/Reader/model/bean + existing Code40 JNI; no user data or APK build.',flush=True)
    with tempfile.TemporaryDirectory(prefix='message-snapshot-') as tmp:
        t=Path(tmp);classes=t/'classes';classes.mkdir()
        def put(name,body):
            p=t/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body);return p
        boundaries=dict(BOUNDARIES)
        dbsource=boundaries['dev/yoo/hooks/api/runtime/WeChatDatabaseApi.java']
        dbsource=dbsource.replace('public boolean strictQuery;', 'public boolean strictQuery, failQuery;')
        anchor='queries.add(sql);queryArgs.add(args==null?List.of():List.copyOf(Arrays.asList(args.clone())));'
        assert dbsource.count(anchor)==1
        boundaries['dev/yoo/hooks/api/runtime/WeChatDatabaseApi.java']=dbsource.replace(anchor,anchor+' if(failQuery)throw new IllegalStateException("synthetic_query_failure");')
        boundaries['dev/yoo/hooks/api/contact/WeChatAccountApi.java']='''package dev.yoo.hooks.api.contact;
public final class WeChatAccountApi {
 public String self="synthetic_self", nextSelf=null; public int reads;
 public String selfWxId(){ reads++; return reads==1 || nextSelf==null ? self : nextSelf; }
}
'''
        foundation=[put('stubs/'+n,b) for n,b in boundaries.items()]
        cp=os.pathsep.join(map(str,[classes]+libs));opts=['--release','17','-encoding','UTF-8','-cp',cp,'-d',str(classes)]
        subprocess.run(javac+opts+list(map(str,foundation+prod)),check=True,timeout=90)
        kt=[model/'WeChatMessage.kt',model/'WeChatMessageTypes.kt',model/'DatabaseChange.kt',BASE/'hooks/items/script/ScriptMessageBean.kt',
            put('stubs/dev/yoo/event/Events.kt',EVENTS),put('stubs/dev/yoo/hooks/api/message/WeChatMessageObserveApi.kt',OBSERVED),
            put('stubs/dev/yoo/hooks/api/core/WeChatApis.kt',APIS),put('stubs/snapshotcompat/Capture.kt',host),
            put('stubs/dev/yoo/utils/HLog.kt','package dev.yoo.utils\nobject HLog { @JvmStatic fun e(text:String,error:Throwable) { throw AssertionError(text,error) } }')]
        subprocess.run(java+['-Xmx384m','-cp',os.pathsep.join(map(str,comp)),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-jvm-target','17','-classpath',cp,'-d',str(classes)]+list(map(str,kt+[store,reader])),check=True,timeout=90)
        suite=put('stubs/snapshotcompat/SnapshotSuite.java',SUITE)
        subprocess.run(javac+opts+list(map(str,[store,reader,suite])),check=True,timeout=90)
        subprocess.run(java+['-Xcheck:jni','-Xmx256m','-cp',cp,'snapshotcompat.SnapshotSuite',str(native)],check=True,timeout=120)
    for p,expected in hashes.items():assert hashlib.sha256(Path(p).read_bytes()).hexdigest()==expected,'Source changed during tests'
    print('Boundary: synthetic database/locking/logging/loaded map, not Android ART, actual transaction timing, native avatar or device acceptance.',flush=True)
if __name__=='__main__':main()
