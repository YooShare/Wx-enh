#!/usr/bin/env python3
"""Offline source-derived image-input routing and Bot mention regressions.

The supplied ZIPs are read-only. Only selected credential-free methods are
extracted; config/data/logs are never read or executed. Real production message
store/change/model/ScriptMessageBean, Rust JNI and Java bridge are fresh-compiled.
WA history/avatar wrappers and the contact avatar method are taken from source.
SQLite, account, HTTP avatar bytes, CDN download, delay and generation/send are
explicit synthetic boundaries. No Gradle, network, Android UI, real API or WeChat.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import shlex
import subprocess
import tempfile
import zipfile
from run_mutable_array_compat_tests import PRODUCTION, ANDROID_CLASS_DEFINER
from run_script_callback_error_tests import balanced_block, kotlin_dependencies
from run_message_source_compat_tests import BOUNDARIES, LISTENER

ROOT = Path(__file__).resolve().parents[1]
JAVA_ROOT = ROOT / 'app/src/main/java'
MODEL = JAVA_ROOT / 'dev/yoo/hooks/api/model'
SCRIPT_ROOT = JAVA_ROOT / 'dev/yoo/hooks/items/script'
MSG_ROOT = JAVA_ROOT / 'dev/yoo/hooks/api/message'


def method(text, signature):
    positions = [m.start() for m in re.finditer(re.escape(signature), text)]
    if len(positions) != 1:
        raise ValueError('Expected unique source method: ' + signature)
    start = positions[0]
    brace = text.index('{', start + len(signature))
    return text[start:brace] + balanced_block(text, brace)


def plugin_source(path):
    with zipfile.ZipFile(path) as archive:
        names = [n for n in archive.namelist() if n.endswith('/main.java') or n == 'main.java']
        if len(names) != 1:
            raise ValueError('Expected exactly one main.java; config/data are never loaded')
        return archive.read(names[0]).decode('utf-8-sig')


DATABASE = r'''package dev.yoo.hooks.api.runtime;
import java.util.*;
public final class WeChatDatabaseApi {
 public List<Map<String,Object>> rows = new ArrayList<>();
 public Map<String,Map<String,Object>> avatars = new LinkedHashMap<>();
 public final List<String> queries = new ArrayList<>();
 public boolean isAvailable(){return true;}
 public android.database.Cursor rawQuery(String s,String[] a){throw new AssertionError("Native DB outside fixture");}
 public String queryFirstString(String s,String[] a,String c){throw new AssertionError("Native DB outside fixture");}
 public String messageTableForTalker(String t){return "";}
 public String quoteTable(String t){return "`"+t+"`";}
 public List<String> messageTables(){return List.of("message");}
 public List<Map<String,Object>> query(String sql,String[] args){
  queries.add(sql);
  if(sql.equals("SELECT reserved2, reserved1 FROM img_flag WHERE username=? LIMIT 1")){
   Map<String,Object> a=avatars.get(args[0]);return a==null?List.of():List.of(a);
  }
  if(!sql.startsWith("SELECT ")||!sql.contains(" FROM "))throw new AssertionError("Unexpected SQL");
  String projection=sql.substring(7,sql.indexOf(" FROM "));
  if(projection.contains("msgSource"))throw new AssertionError("Invented source SQL column");
  List<Map<String,Object>> result=new ArrayList<>();
  for(Map<String,Object> row:rows){
   int p=0;
   if(sql.contains("talker=?")&&!Objects.equals(row.get("talker"),args[p++]))continue;
   if(sql.contains("msgSvrId=?")&&((Number)row.get("msgSvrId")).longValue()!=Long.parseLong(args[p++]))continue;
   if(sql.contains("msgId=?")&&((Number)row.get("msgId")).longValue()!=Long.parseLong(args[p++]))continue;
   if(sql.contains("createTime>?")&&((Number)row.get("createTime")).longValue()<=Long.parseLong(args[p++]))continue;
   if(sql.contains("createTime>=?")&&((Number)row.get("createTime")).longValue()<Long.parseLong(args[p++]))continue;
   if(sql.contains("createTime<=?")&&((Number)row.get("createTime")).longValue()>Long.parseLong(args[p++]))continue;
   result.add(row);
  }
  Comparator<Map<String,Object>> c=Comparator.comparingLong((Map<String,Object> r)->((Number)r.get("createTime")).longValue())
    .thenComparingLong(r->((Number)r.get("msgId")).longValue());
  if(sql.contains(" DESC"))c=c.reversed();result.sort(c);
  int limit=sql.contains("LIMIT ?")?Integer.parseInt(args[args.length-1]):sql.contains("LIMIT 1")?1:result.size();
  List<Map<String,Object>> projected=new ArrayList<>();
  for(Map<String,Object> r:result.subList(0,Math.min(result.size(),limit))){
   if(projection.equals("*")){projected.add(new LinkedHashMap<>(r));continue;}
   Map<String,Object> out=new LinkedHashMap<>();
   for(String col:projection.split(",")){col=col.trim();if(!r.containsKey(col))throw new AssertionError("Unknown projection "+col);out.put(col,r.get(col));}
   projected.add(out);
  }
  return projected;
 }
}'''

EVENTS = '''package dev.yoo.event
object Events {
 class MessageReceived {
  val xml=""; val sender=""; val talker=""; val content=""; val msgType=""; val source=""
  val msgSource=""; val selfWxId=""; val createTimeSeconds=0L; val msgSvrId=0L; val outgoing=false
 }
}
'''
OBSERVED = '''package dev.yoo.hooks.api.message
import dev.yoo.hooks.api.model.*
class WeChatMessageObserveApi {
 class ObservedMessage {
  val message: WeChatMessage = WeChatMessage.fromTransient("", "", "", 0L, false)
  val storedMessage: WeChatMessage? = null
  val xml=""; val sender=""; val talker=""; val content=""; val source=""; val kind=""; val nativeUrl=""
  val msgSource=""
  val imageMsg: WeChatImageMsg?=null; val quoteMsg: WeChatQuoteMsg?=null; val fileMsg: WeChatFileMsg?=null
  val transferMsg: WeChatTransferMsg?=null; val patMsg: WeChatPatMsg?=null
  fun getMsgId()=0L; fun getType()=0; fun getSendTalker()=""; fun getCreateTime()=0L
  fun getAtUserList(): List<String> = emptyList()
  __BOOLEANS__
 }
}
'''.replace('__BOOLEANS__', '\n  '.join('fun ' + name + '()=false' for name in (
    'isSend','isGroupChat','isChatroom','isImChatroom','isPrivateChat','isOpenIM','isOfficialAccount',
    'isText','isImage','isVoice','isVideo','isApp','isEmoji','isLocation','isSystem','isRedPacket',
    'isTransfer','isQuote','isFile','isLink','isMusic','isNote','isShareCard','isVoip','isVoipVoice',
    'isVoipVideo','isVideoNumberVideo','isPat','isRecalled','isAnnounceAll','isNotifyAll','isAtMe')))
APIS = '''package dev.yoo.hooks.api.core
import dev.yoo.hooks.api.message.WeChatMessageStoreApi
import fixture.SourceBoundContact
object WeChatApis {
 @JvmField var storeInstance: WeChatMessageStoreApi? = null
 @JvmField var contactInstance: SourceBoundContact? = null
 @JvmStatic fun messageStore() = storeInstance
 @JvmStatic fun message() = Messages()
 @JvmStatic fun contact() = Contacts()
 class Messages { fun store() = storeInstance }
 class Contacts { fun contacts() = contactInstance }
}
'''
SCRIPT_BOUNDARY = r'''
import java.io.*;
import java.util.*;
import org.json.*;
import android.text.TextUtils;
String DEFAULT_BASE_URL="http://synthetic.invalid";
String DEFAULT_MODEL="synthetic";
String DEFAULT_QUALITY="standard";
String DEFAULT_RESPONSE_FORMAT="b64_json";
int DEFAULT_TIMEOUT=120, DEFAULT_N=1;
String getLoginWxid(){return "synthetic_self";}
boolean getBoolean(String key,boolean fallback){return true;}
String getString(String key,String fallback){return fallback;}
int getInt(String key,int fallback){return fallback;}
String getAvatarUrl(String user,boolean big){return wa.getAvatarUrl(user,big);}
void sendText(String talker,String value){fixture.sent(talker);}
void downloadImg(Object image,String path){fixture.download(image,path);}
void delay(long millis,Runnable action){fixture.delay(millis,action);}
String[] httpPostWithError(String url,String key,String body,int timeout){
 fixture.captureText(url,body);
 return new String[] {"{\"data\":[]}",null};
}
String[] httpMultipartPost(String url,String model,String prompt,String quality,String format,int n,ArrayList paths,String key,int timeout){
 fixture.captureEdit(url,prompt,paths);
 return new String[] {"{\"data\":[]}",null};
}
'''
BOT_BOUNDARY = r'''
import java.util.*;
import android.text.TextUtils;
String myWxid="synthetic_self";
String CONFIG_FILE="synthetic", KEY_ENABLE_VISION="vision",KEY_BOT_NAME="name",KEY_PROBABILITY="probability";
HashSet sentByAiCache=new HashSet();
HashMap focusExpiryMap=new HashMap(),focusSenderMap=new HashMap(),pendingTasks=new HashMap();
boolean getBoolean(String a,String b,boolean f){return false;}
String getString(String a,String b,String f){return f;}
int getInt(String a,String b,int f){return b.equals("ai_switch") ? 1 : 0;}
String getMemberDisplayName(String room,String sender){return "SyntheticMember";}
String getSelfName(String room){return "SyntheticSelf";}
boolean hasRecentMessageFromMe(String room){return false;}
String stripMentions(String content,String talker,Object message){return content;}
void updateMessageHistory(String room,String sender,String content,String role,String name){}
void enqueueMessageToBuffer(String room,String sender,String name,String content,Object message,boolean force){fixture.bot(room,sender,force);}
'''

HOST = r'''package fixture;
import dev.yoo.hooks.api.core.WeChatApis;
import dev.yoo.hooks.api.message.*;
import dev.yoo.hooks.api.model.*;
import dev.yoo.hooks.api.runtime.*;
import dev.yoo.hooks.api.contact.WeChatAccountApi;
import dev.yoo.hooks.items.script.*;
import dev.yoo.hooks.items.script.engine.*;
import me.hd.wauxv.data.bean.MsgInfoBean;
import me.yun.bsh.rust.BshEngine;
import android.content.ContentValues;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class ImageRouteSuite {
 static final String ROOM="synthetic_room@chatroom",SELF="synthetic_self",A="synthetic_a",B="synthetic_b";
 static final String MD5="0123456789abcdef0123456789abcdef";
 static final long NOW=1900000000000L;
 static int checks;
 static volatile Fixture current;
 static void eq(Object a,Object b,String label){checks++;if(!Objects.equals(a,b))throw new AssertionError(label+" expected="+a+" actual="+b);}
 static byte[] source(String users){
  byte[] s=("<msgsource><atuserlist><![CDATA["+users+"]]></atuserlist></msgsource>").getBytes(StandardCharsets.UTF_8);
  ByteBuffer b=ByteBuffer.allocate(1+2+4+2+s.length+1);b.put((byte)'{').putShort((short)0).putInt(0).putShort((short)s.length).put(s).put((byte)'}');return b.array();
 }
 static Map<String,Object> row(long id,int type,String body,String users,boolean outgoing){
  Map<String,Object> r=new LinkedHashMap<>();
  r.put("msgId",id);r.put("msgSvrId",id+1000);r.put("type",type);r.put("status",2);r.put("isSend",outgoing?1:0);
  r.put("createTime",NOW-id);r.put("talker",ROOM);r.put("content",outgoing?body:A+":\n"+body);
  r.put("imgPath","");r.put("reserved","");r.put("transContent","");r.put("flag",0);r.put("lvbuffer",source(users));return r;
 }
 static String quote(String title,boolean image,boolean unmatched){
  String content=image?"&lt;msg&gt;&lt;img md5=&quot;"+(unmatched?"ffffffffffffffffffffffffffffffff":MD5)+"&quot;/&gt;&lt;/msg&gt;":"synthetic text";
  return "<msg><appmsg><title><![CDATA["+title+"]]></title><type>57</type><refermsg><type>"+(image?3:1)
   +"</type><svrid>1010</svrid><fromusr>"+ROOM+"</fromusr><chatusr>"+A+"</chatusr><content>"+content+"</content></refermsg></appmsg></msg>";
 }
 static String image(){return "<msg><img md5=\""+MD5+"\" aeskey=\"synthetic-key\" cdnbigimgurl=\"synthetic-cdn-id\" hdlength=\"4\" length=\"3\"/></msg>";}
 static final class LocalConnection extends HttpURLConnection {
  LocalConnection(URL url){super(url);}
  public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}
  public InputStream getInputStream(){
   String name=url.getPath();
   if(!url.getHost().equals("synthetic.invalid")||!name.startsWith("/avatar/"))throw new AssertionError("All unknown network blocked");
   String user=name.substring(8);
   if(!List.of(A,B,SELF).contains(user))throw new AssertionError("Unknown synthetic avatar");
   current.avatarRequests.add(user);
   return new ByteArrayInputStream(("AVATAR:"+user).getBytes(StandardCharsets.UTF_8));
  }
 }
 public static final class Fixture {
  final Path root;
  final List<String> avatarRequests=new ArrayList<>(),inputs=new ArrayList<>();
  int sends,downloads,delays,generations,botCalls;
  String prompt;
  Fixture(Path root){this.root=root;}
  public void sent(String room){eq(ROOM,room,"send target");sends++;}
  public void delay(long time,Runnable action){eq(3000L,time,"plugin delay value");delays++;action.run();}
  public void download(Object image,String target) throws Exception {
   eq(true,image instanceof MsgInfoBean.ImageMsg,"real WA image object type");MsgInfoBean.ImageMsg i=(MsgInfoBean.ImageMsg)image;
   eq(MD5,i.getMd5(),"md5 preserved");eq("synthetic-cdn-id",i.getBigImgUrl(),"HD CDN id preserved");
   eq("synthetic-key",i.getKey(),"image key preserved");eq(4,i.getBigLength(),"HD length preserved");
   Path path=Path.of(target).toAbsolutePath().normalize();eq(true,path.startsWith(root),"download stays temporary");
   Files.write(path,"QUOTE".getBytes(StandardCharsets.UTF_8));downloads++;
  }
  public void captureText(String url,String body) throws Exception {
   eq("http://synthetic.invalid/v1/images/generations",url,"text selects generation endpoint");
   capture(new org.json.JSONObject(body).getString("prompt"),List.of());
  }
  public void captureEdit(String url,String text,List<?> paths) throws Exception {
   eq("http://synthetic.invalid/v1/images/edits",url,"images select edit endpoint");
   eq(false,paths.isEmpty(),"edits require real local image bytes");
   capture(text,paths);
  }
  private void capture(String text,List<?> paths) throws Exception {
   prompt=text;
   for(Object p:paths){Path path=Path.of(p.toString()).normalize();eq(true,path.startsWith(root),"image stays temporary");
    inputs.add(Files.readString(path,StandardCharsets.UTF_8));}
   generations++;
  }
  public void bot(String room,String sender,boolean force){eq(ROOM,room,"Bot room");eq(A,sender,"Bot sender");eq(false,force,"incoming mention/hash not forced");botCalls++;}
 }
 static ScriptMessageBean event(Map<String,Object> row,WeChatMessageStoreApi store){
  WeChatDatabaseListenerApi listener=new WeChatDatabaseListenerApi();
  WeChatMessageChangeApi api=new WeChatMessageChangeApi(listener,store,new WeChatAccountApi(),s->{});
  List<WeChatMessage> received=new ArrayList<>();api.subscribe(c->received.add(c.message));api.install();
  ContentValues values=new ContentValues();row.forEach(values::put);
  listener.emit(new DatabaseChange(DatabaseChange.INSERT,"message",null,values,null,null,((Number)row.get("msgId")).longValue(),"synthetic_insert"));
  eq(1,received.size(),"real DB change dispatch count");return new ScriptMessageBean(received.get(0));
 }
 static RustScriptInterpreter interpreter(Path dir,String boundary,String logic,SourceBoundWa wa,Fixture fixture) throws Exception {
  RustScriptInterpreter e=new RustScriptInterpreter();e.addClassLoader(ImageRouteSuite.class.getClassLoader());
  ScriptPluginEnvironment.bindDirectories(e,dir.toFile(),dir.toFile(),dir.toFile());e.set("wa",wa);e.set("fixture",fixture);
  e.eval(boundary);e.eval(logic);return e;
 }
 public static void main(String[] args) throws Exception {
  BshEngine.setLibraryLoader(()->System.load(args[0]));
  URL.setURLStreamHandlerFactory(protocol->new URLStreamHandler(){protected URLConnection openConnection(URL url){return new LocalConnection(url);}});
  Path root=Path.of(args[1]);String logic=Files.readString(Path.of(args[2])),boundary=Files.readString(Path.of(args[3]));
  String botLogic=Files.readString(Path.of(args[4])),botBoundary=Files.readString(Path.of(args[5]));
  WeChatDatabaseApi db=new WeChatDatabaseApi();db.rows=List.of(row(10,3,image(),"",false));
  for(String u:List.of(A,B,SELF))db.avatars.put(u,Map.of("reserved1","http://synthetic.invalid/avatar/"+u,"reserved2",""));
  WeChatMessageStoreApi store=new WeChatMessageStoreApi(db,new WeChatAccountApi(),s->{});
  WeChatApis.storeInstance=store;WeChatApis.contactInstance=new SourceBoundContact(db);SourceBoundWa wa=new SourceBoundWa();
  String[][] cases={
   {"text","/gpt synthetic","","0",""},
   {"at-one","/gpt synthetic @A",A,"0","AVATAR:"+A},
   {"at-two","/gpt synthetic @A @B",A+","+B,"0","AVATAR:"+A+",AVATAR:"+B},
   {"at-me","/gpt synthetic @me","","0","AVATAR:"+A},
   {"quote-image","/gpt synthetic","","1","QUOTE"},
   {"quote-at-one","/gpt synthetic @A",A,"1","QUOTE,AVATAR:"+A},
   {"quote-at-two","/gpt synthetic @A @B",A+","+B,"1","QUOTE,AVATAR:"+A+",AVATAR:"+B},
   {"quote-multiline","/gpt first\nsecond","","1","QUOTE"},
   {"preset-at-one","/gpt syntheticPreset @A",A,"0","AVATAR:"+A},
   {"quote-text","/gpt synthetic","","2",""},
   {"missing-quote","/gpt synthetic","","3","NO_GENERATION"}
  };
  for(String[] c:cases){
   Path dir=Files.createDirectory(root.resolve(c[0]));current=new Fixture(dir);
   Files.writeString(dir.resolve("gpt_image2_preset_config.json"),"[{\"name\":\"syntheticPreset\",\"desc\":\"合成预设🙂\"}]");
   int mode=Integer.parseInt(c[3]);String content=mode==0?c[1]:quote(c[1],mode!=2,mode==3);
   ScriptMessageBean bean=event(row(500,mode==0?1:0x39000031,content,c[2],false),store);
   eq(c[2].isEmpty()?List.of():List.of(c[2].split(",")),bean.getAtUserList(),"mention IDs via real bean");
   try(RustScriptInterpreter e=interpreter(dir,boundary,logic,wa,current)){
    e.set("__fixture_msg",bean);e.eval("onHandleMsg(__fixture_msg);");
    if(mode==3){eq(0,current.generations,"missing quote never generates unrelated image");eq(1,current.sends,"missing quote gives feedback");}
    else {
     eq(1,current.generations,"exactly one generation");
     eq(c[4].isEmpty()?List.of():List.of(c[4].split(",")),current.inputs,"ordered image inputs");
     eq(mode==1?1:0,current.downloads,"quote download count");
     eq(mode==1?1:0,current.delays,"quote delayed worker");
     eq(current.inputs.size()-(mode==1?1:0),current.avatarRequests.size(),"avatar HTTP bytes consumed");
     if(c[0].startsWith("preset"))eq(true,current.prompt.startsWith("合成预设🙂"),"complete UTF8 preset applied");
    }
   }
   System.out.println("PASS source-derived image route "+c[0]);
  }
  String[][] bots={{"mention","hello @self",SELF,"1"},{"hash","#hello","","1"},
   {"others","hello @A",A,"0"},{"typed-only","hello @self","","0"},{"all","@all","notify@all","0"}};
  for(String[] c:bots){
   Path dir=Files.createDirectory(root.resolve("bot-"+c[0]));current=new Fixture(dir);
   ScriptMessageBean bean=event(row(501,1,c[1],c[2],false),store);
   try(RustScriptInterpreter e=interpreter(dir,botBoundary,botLogic,wa,current)){
    e.set("__fixture_msg",bean);e.eval("onHandleMsg(__fixture_msg);");eq(Integer.parseInt(c[3]),current.botCalls,"Bot trigger decision");
   }
   System.out.println("PASS source-derived Bot trigger "+c[0]);
  }
  System.out.println("Image/Bot source-derived routing PASS: image_cases="+cases.length+"; bot_cases="+bots.length+"; checks="+checks+"; network=blocked; all generation/send/CDN=synthetic");
 }
}'''


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--native-library', required=True, type=Path)
    shengtu_input = p.add_mutually_exclusive_group(required=True)
    shengtu_input.add_argument('--shengtu-zip', type=Path)
    shengtu_input.add_argument('--shengtu-source', type=Path,
                               help='Explicitly supplied pre-reviewed, sanitized source; no installed plugin/config access')
    bot_input = p.add_mutually_exclusive_group(required=True)
    bot_input.add_argument('--bot-zip', type=Path)
    bot_input.add_argument('--bot-source', type=Path,
                           help='Explicitly supplied pre-reviewed, sanitized source; only selected methods execute')
    p.add_argument('--json-jar', type=Path, default=ROOT.parent/'toolchain/json-20240303.jar')
    args = p.parse_args()
    native = args.native_library.resolve(strict=True)
    shengtu = (args.shengtu_source.resolve(strict=True).read_text(encoding='utf-8')
               if args.shengtu_source else plugin_source(args.shengtu_zip.resolve(strict=True)))
    bot = (args.bot_source.resolve(strict=True).read_text(encoding='utf-8')
           if args.bot_source else plugin_source(args.bot_zip.resolve(strict=True)))
    shengtu_logic = '\n'.join(method(shengtu, s) for s in (
        'String readPresets()', 'void writePresets(String data)',
        'void onHandleMsg(Object msgInfoBean)',
        'void executeGenerationFlow(final String talker, String promptText, String localQuotePath, ArrayList avatarUrls)',
        'String[] callApiWithFallback(String baseUrl, String apiKey, String model, String prompt, int timeout, String backupBaseUrl, String backupApiKey, String backupModel, ArrayList imagePaths)',
        'String[] callTextToImageApi(String baseUrl, String apiKey, String model, String prompt, int timeout)',
        'String[] callImageEditApi(String baseUrl, String apiKey, String model, String prompt, ArrayList imagePaths, int timeout)'))
    bot_logic = '\n'.join(method(bot, s) for s in (
        'public void onHandleMsg(Object msgInfoBean)',
        'private void handleIncomingMessage(String talker, String sender, boolean isSend, String displayName, String content, Object msgInfoBean, boolean isAtMe, boolean isImageResult)',
        'private boolean callBool(Object obj, String method)', 'private String callStr(Object obj, String method)'))
    if re.search(r'sk-[A-Za-z0-9_-]{10,}|Bearer\s+[^"\s]+', shengtu_logic + bot_logic):
        raise ValueError('Unexpected credential-like literal in selected methods; refusing to write or execute')
    wa_source = (SCRIPT_ROOT/'ScriptWaBridge.kt').read_text(encoding='utf-8')
    wa_methods = '\n'.join(method(wa_source, s) for s in (
        'fun queryHistoryMsg(talker: String?, startTime: Long, count: Int)',
        'fun queryHistoryMsg(talker: String?, startTime: Long, isAsc: Boolean, count: Int)',
        'fun getAvatarUrl(username: String?, isBigHeadImg: Boolean)'))
    runtime = (SCRIPT_ROOT/'ScriptPluginRuntime.kt').read_text(encoding='utf-8')
    wrappers = re.findall(r'^\s*List queryHistoryMsg\([^\n]+$', runtime, re.M)
    if len(wrappers) != 2:
        raise ValueError('Expected actual three/four argument global wrappers')
    script_boundary = SCRIPT_BOUNDARY + '\n' + '\n'.join(wrappers)
    contacts_path = JAVA_ROOT/'dev/yoo/hooks/api/contact/WeChatContactApi.java'
    contacts = contacts_path.read_text(encoding='utf-8')
    contact_method = method(contacts, 'public String getAvatarUrl(String wxId, boolean isBigHeadImg)')
    contact_java = '''package fixture;
import java.util.*;
import android.text.TextUtils;
import dev.yoo.hooks.api.runtime.WeChatDatabaseApi;
public class SourceBoundContact {
 private final WeChatDatabaseApi databaseApi;
 public SourceBoundContact(WeChatDatabaseApi db){databaseApi=db;}
 private static String str(Map<String,Object> row,String key){Object v=row.get(key);return v==null?"":v.toString();}
''' + contact_method + '\n}\n'
    wa_kotlin = '''package fixture
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.items.script.ScriptMessageBean
import me.hd.wauxv.data.bean.MsgInfoBean
class SourceBoundWa {
''' + wa_methods + '\n}\n'
    sources = [ROOT / n for n in PRODUCTION]
    sources += sorted((SCRIPT_ROOT/'engine/preprocess').glob('*.java'))
    sources += [ANDROID_CLASS_DEFINER, JAVA_ROOT/'me/hd/wauxv/data/bean/MsgInfoBean.java']
    models = [MODEL/'WeChatMessage.kt',MODEL/'WeChatMessageTypes.kt',MODEL/'DatabaseChange.kt',SCRIPT_ROOT/'ScriptMessageBean.kt']
    messages = [MSG_ROOT/'WeChatMessageStoreApi.java',MSG_ROOT/'WeChatMessageChangeApi.java']
    helpers = [MSG_ROOT/'MessageSourceReader.java']
    tracked = sources + models + messages + helpers + [SCRIPT_ROOT/'ScriptWaBridge.kt',SCRIPT_ROOT/'ScriptPluginRuntime.kt',contacts_path,Path(__file__).resolve()]
    hashes = {str(s.relative_to(ROOT)):hashlib.sha256(s.read_bytes()).hexdigest() for s in tracked}
    compiler, libraries = kotlin_dependencies()
    libraries.append(args.json_jar.resolve(strict=True))
    java = shlex.split(os.environ.get('JAVA','java')); javac = shlex.split(os.environ.get('JAVAC','javac'))
    print('Source-derived image/Bot routing: real model/store/change/bean/JNI; account/DB/HTTP/CDN/delay/generation are synthetic.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-image-route-') as tmp:
        temp=Path(tmp); classes=temp/'classes';classes.mkdir(); data=temp/'data';data.mkdir()
        cp=os.pathsep.join(map(str,[classes]+libraries))
        boundaries=dict(BOUNDARIES);boundaries['dev/yoo/hooks/api/runtime/WeChatDatabaseApi.java']=DATABASE
        foundation=[]
        def put(name,body):
            target=temp/name;target.parent.mkdir(parents=True,exist_ok=True);target.write_text(body,encoding='utf-8');return target
        for name,body in boundaries.items():foundation.append(put('boundaries/'+name,body))
        foundation.append(put('boundaries/fixture/SourceBoundContact.java',contact_java))
        k=[put('boundaries/dev/yoo/event/Events.kt',EVENTS),put('boundaries/dev/yoo/hooks/api/message/WeChatMessageObserveApi.kt',OBSERVED),
           put('boundaries/dev/yoo/hooks/api/core/WeChatApis.kt',APIS),put('boundaries/fixture/SourceBoundWa.kt',wa_kotlin)]
        listener=put('boundaries/dev/yoo/hooks/api/runtime/WeChatDatabaseListenerApi.java',LISTENER)
        host=put('boundaries/fixture/ImageRouteSuite.java',HOST)
        script=put('selected-image-logic.bsh',shengtu_logic); b=put('image-boundary.bsh',script_boundary)
        bot_script=put('selected-bot-trigger.bsh',bot_logic); bot_b=put('bot-boundary.bsh',BOT_BOUNDARY)
        opts=['--release','17','-encoding','UTF-8','-cp',cp,'-d',str(classes)]
        subprocess.run(javac+opts+list(map(str,foundation+sources+helpers)),check=True,timeout=120)
        subprocess.run(java+['-Xmx384m','-cp',os.pathsep.join(map(str,compiler)),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                            '-no-stdlib','-no-reflect','-jvm-target','17','-classpath',cp,'-d',str(classes)]
                       +list(map(str,models+k+messages+[listener])),check=True,timeout=120)
        subprocess.run(javac+opts+list(map(str,messages+[listener,host])),check=True,timeout=120)
        subprocess.run(java+['-Xcheck:jni','-Xmx384m','-cp',cp,'fixture.ImageRouteSuite',str(native),str(data),
                            str(script),str(b),str(bot_script),str(bot_b)],check=True,timeout=120)
    for name,digest in hashes.items():
        if hashlib.sha256((ROOT/name).read_bytes()).hexdigest()!=digest:raise ValueError('Production source changed during regression: '+name)
        print('source_sha256='+digest+' '+name)
    print('native_library_sha256='+hashlib.sha256(native.read_bytes()).hexdigest())
    print('selected_shengtu_logic_sha256='+hashlib.sha256(shengtu_logic.encode()).hexdigest())
    print('selected_bot_trigger_sha256='+hashlib.sha256(bot_logic.encode()).hexdigest())


if __name__=='__main__':
    main()
