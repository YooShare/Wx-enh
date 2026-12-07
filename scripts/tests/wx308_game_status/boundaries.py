"""Synthetic boundaries only. No WeChat classes or Android runtime are executed."""
JAVA = {
'android/content/Context.java': '''package android.content; public class Context {public Context getApplicationContext(){return this;} }''',
'android/text/Editable.java': 'package android.text; public interface Editable extends CharSequence {}',
'android/text/TextWatcher.java': 'package android.text;public interface TextWatcher {void afterTextChanged(Editable e);}',
'android/widget/EditText.java': 'package android.widget;public class EditText {}',
'com/tencent/mm/ui/widget/MMEditText.java': 'package com.tencent.mm.ui.widget;public class MMEditText extends android.widget.EditText {}',
'com/tencent/mm/api/IEmojiInfo.java': 'package com.tencent.mm.api;public interface IEmojiInfo {}',
'com/tencent/mm/storage/f9.java': 'package com.tencent.mm.storage;public class f9 {}',
'com/tencent/mm/plugin/msg/MsgIdTalker.java': 'package com.tencent.mm.plugin.msg;public class MsgIdTalker {}',
'fixtures/Extra.java': 'package fixtures;public class Extra {}',
'fixtures/WrongEmoji.java': 'package fixtures;public class WrongEmoji {}',
'fixtures/WrongParent.java': 'package fixtures;public class WrongParent {public long field_size;}',
'com/tencent/mm/storage/emotion/EmojiInfo.java': '''package com.tencent.mm.storage.emotion;
public class EmojiInfo extends fixtures.WrongParent implements com.tencent.mm.api.IEmojiInfo {
 public static boolean failCopy;
 public String field_md5="",field_content="",field_name="",field_svrid="",field_groupId="",field_designerID="",field_thumbUrl="";
 public int field_size,field_catalog,field_reserved3,field_reserved4,field_source;
 public EmojiInfo(){} public EmojiInfo(com.tencent.mm.api.IEmojiInfo source){if(failCopy)throw new IllegalStateException("copy failure");EmojiInfo s=(EmojiInfo)source;
 field_md5=s.field_md5;field_content=s.field_content;field_name=s.field_name;field_svrid=s.field_svrid;field_groupId=s.field_groupId;
 field_designerID=s.field_designerID;field_thumbUrl=s.field_thumbUrl;field_size=s.field_size;field_catalog=s.field_catalog;field_reserved3=s.field_reserved3;field_reserved4=s.field_reserved4;field_source=s.field_source;}
}''',
'com/tencent/mm/plugin/textstatus/ui/TextStatusDoWhatActivityV2.java': '''package com.tencent.mm.plugin.textstatus.ui;
public class TextStatusDoWhatActivityV2 {
 public final int limit=Integer.parseInt("10"); public int other=10; public static final int staticLimit=10;
 public com.tencent.mm.ui.widget.MMEditText editor=new com.tencent.mm.ui.widget.MMEditText();public android.widget.EditText custom=new android.widget.EditText();
}''',
'com/tencent/mm/plugin/textstatus/ui/k6.java': '''package com.tencent.mm.plugin.textstatus.ui;
public class k6 implements android.text.TextWatcher {
 public final TextStatusDoWhatActivityV2 owner;public int observed;public boolean fail;
 public k6(TextStatusDoWhatActivityV2 a){owner=a;}
 public void afterTextChanged(android.text.Editable e){observed=owner.limit;if(fail)throw new IllegalStateException("host failure");}
}''',
'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils;import java.lang.reflect.*;import java.util.*;
public final class KavaReflector {
 public static String failField;public static boolean wrongField;
 public interface Invoker{Object invoke(Method m,Object receiver,Object[] args)throws Exception;}public static Invoker delegate;
 public static Class<?> loadClass(String n,ClassLoader l){try{return Class.forName(n,false,l);}catch(Exception e){return null;}}
 public static List<Field> declaredFields(Class<?> c){return Arrays.asList(c.getDeclaredFields());}
 public static List<Method> declaredMethods(Class<?> c){return Arrays.asList(c.getDeclaredMethods());}
 public static Field findFieldRecursive(Class<?> c,String n){if(wrongField&&n.equals("field_size"))try{return fixtures.WrongParent.class.getField(n);}catch(Exception e){return null;}
 while(c!=null){try{Field f=c.getDeclaredField(n);f.setAccessible(true);return f;}catch(NoSuchFieldException e){c=c.getSuperclass();}}return null;}
 public static Constructor<?> findConstructor(Class<?> c,Class<?>... p){try{Constructor<?> v=c.getDeclaredConstructor(p);v.setAccessible(true);return v;}catch(Exception e){return null;}}
 public static Object newInstanceOrThrow(Constructor<?> c,Object... a)throws Exception{return c.newInstance(a);}
 public static Object readField(Field f,Object r){try{f.setAccessible(true);return f.get(r);}catch(Exception e){return null;}}
 public static boolean writeField(Field f,Object r,Object v){try{if(f.getName().equals(failField))return false;f.setAccessible(true);f.set(r,v);return true;}catch(Exception e){return false;}}
 public static boolean isStatic(Field f){return Modifier.isStatic(f.getModifiers());}
 public static Object invokeOrThrow(Method m,Object r,Object... a)throws Exception {return delegate==null?m.invoke(r,a):delegate.invoke(m,r,a);}
}''',
'dev/yoo/compat/xposed/XC_MethodHook.java': '''package dev.yoo.compat.xposed;import java.lang.reflect.*;import java.util.*;
public abstract class XC_MethodHook {
 protected void beforeHookedMethod(MethodHookParam p)throws Throwable{}protected void afterHookedMethod(MethodHookParam p)throws Throwable{}
 public void callBefore(MethodHookParam p)throws Throwable{beforeHookedMethod(p);} public void callAfter(MethodHookParam p)throws Throwable{afterHookedMethod(p);}
 public static final class MethodHookParam {public Member method;public Object thisObject;public Object[] args;public boolean early;private Object result;private Throwable error;private final Map<String,Object> extras=new HashMap<>();
 public Object getResult(){return result;}public void setResult(Object v){result=v;early=true;}public Throwable getThrowable(){return error;}public void setThrowable(Throwable v){error=v;early=true;}
 public void setObjectExtra(String k,Object v){extras.put(k,v);} public Object getObjectExtra(String k){return extras.get(k);}}
 public static class Unhook {public boolean active=true;public final Method method;public final XC_MethodHook callback;public Unhook(Method m,XC_MethodHook c){method=m;callback=c;}public void unhook(){active=false;}}
}''',
'fixtures/NativeEmojis.java': '''package fixtures;import com.tencent.mm.storage.emotion.EmojiInfo;import dev.yoo.compat.GameEmojiContract;
public final class NativeEmojis {
 public static boolean partiallyMeasured;
 public static boolean measured(int game,int value){return game==1?value==2:value==1||value==4||value==6;}
 public static EmojiInfo result(int game,int value){GameEmojiContract.Result r=GameEmojiContract.result(game,value);EmojiInfo e=new EmojiInfo();e.field_md5=r.md5;e.field_name=r.name;e.field_catalog=game==1?49:50;e.field_groupId="native-"+game;e.field_size=partiallyMeasured&&!measured(game,value)?0:3100+value;e.field_content="<gameext type=\\\""+game+"\\\" content=\\\""+(game==1?value:value+3)+"\\\" ></gameext>";return e;}}

''',
'fixtures/SendService.java': '''package fixtures;
import com.tencent.mm.storage.emotion.EmojiInfo;import com.tencent.mm.storage.f9;import com.tencent.mm.plugin.msg.MsgIdTalker;import dev.yoo.utils.KavaReflector;import dev.yoo.compat.GameEmojiContract;
public class SendService {public int sends;public Object last;public android.content.Context lastContext;public boolean useTask;public EmojiInfo queued;
 public void send(String to,EmojiInfo emoji,f9 message,MsgIdTalker talker,Extra extra,int flags){sends++;last=emoji;}
 public boolean task(String to,EmojiInfo emoji,f9 message,MsgIdTalker talker,Extra extra,int flags){queued=emoji;return true;}
 public boolean manager(android.content.Context c,String to,String md5,MsgIdTalker talker,int flags)throws Exception{
 lastContext=c;int game=GameEmojiContract.identifierGame(md5);EmojiInfo random=NativeEmojis.result(game,1);
 Object[] args={to,random,null,talker,null,flags};Class<?>[] types={String.class,EmojiInfo.class,f9.class,MsgIdTalker.class,Extra.class,int.class};
 if(useTask && Boolean.TRUE.equals(KavaReflector.invokeOrThrow(getClass().getMethod("task",types),this,args)))return true;
 KavaReflector.invokeOrThrow(getClass().getMethod("send",types),this,args);return true;}
 public void deliverTask(){sends++;last=queued;}
}''',
}

KOTLIN = {
'android/os/Runtime.kt': '''package android.os
class Bundle
class Looper {companion object {private val main=Looper();@JvmStatic fun getMainLooper()=main;@JvmStatic fun myLooper()=main}}
class Handler(looper:Looper) {
 fun post(task:Runnable):Boolean {immediate+=task;return true}
 fun postDelayed(task:Runnable,delay:Long):Boolean {delayed+=task;return true}
 fun removeCallbacks(task:Runnable){immediate.remove(task);delayed.remove(task)}
 companion object {val immediate=ArrayList<Runnable>();val delayed=ArrayList<Runnable>();fun drain(){val list=immediate.toList();immediate.clear();list.forEach{it.run()}};fun expire(){val list=delayed.toList();delayed.clear();list.forEach{it.run()}}}
}''',
'android/app/Runtime.kt': '''package android.app
import android.os.Bundle
open class Application:android.content.Context(){
 val callbacks=ArrayList<ActivityLifecycleCallbacks>()
 fun registerActivityLifecycleCallbacks(callback:ActivityLifecycleCallbacks){callbacks+=callback}
 fun unregisterActivityLifecycleCallbacks(callback:ActivityLifecycleCallbacks){callbacks.remove(callback)}
 interface ActivityLifecycleCallbacks {
 fun onActivityCreated(activity:Activity,state:Bundle?);fun onActivityStarted(activity:Activity);fun onActivityResumed(activity:Activity);fun onActivityPaused(activity:Activity);fun onActivityStopped(activity:Activity);fun onActivitySaveInstanceState(activity:Activity,state:Bundle);fun onActivityDestroyed(activity:Activity)
 }
}
class View {fun postOnAnimation(task:Runnable){frames+=task};companion object {val frames=ArrayList<Runnable>();fun advance(){val list=frames.toList();frames.clear();list.forEach{it.run()}}}}
class Window {val decorView=View()}
open class Activity:android.content.Context(){val application=Application();val window=Window();var isFinishing=false;var isDestroyed=false
 override fun getApplicationContext():android.content.Context=application
 fun destroy(){isDestroyed=true;application.callbacks.toList().forEach{it.onActivityDestroyed(this)}}
}''',
'dev/yoo/utils/HLog.kt': '''package dev.yoo.utils
object HLog {@JvmStatic fun e(message:String,error:Throwable?=null){}}''',
'dev/yoo/preferences/YooStorage.kt': '''package dev.yoo.preferences
class Prefs {val values=HashMap<String,Any>();fun getBoolean(k:String,d:Boolean)=values[k] as? Boolean?:d;fun getInt(k:String,d:Int)=values[k] as? Int?:d}
object YooStorage {val configs=HashMap<String,Prefs>();@JvmStatic fun preferences(c:android.content.Context,n:String)=configs.getOrPut(n){Prefs()}}
''',
'dev/yoo/event/Events.kt': '''package dev.yoo.event
object Events {class DexReady}''',
'dev/yoo/ui/Settings.kt': '''package dev.yoo.ui
interface FeatureSettingsProvider {companion object {const val CATEGORY_PRACTICAL="p";const val CATEGORY_ENTERTAINMENT="e"}}
open class SimpleFeatureSettingsProvider(a:String,b:String,c:String,d:String):FeatureSettingsProvider
''',
'dev/yoo/hooks/core/Runtime.kt': '''package dev.yoo.hooks.core
import java.lang.reflect.Method
import dev.yoo.compat.xposed.XC_MethodHook
class FeatureContext(private val app:android.content.Context) {fun hostContext()=app;fun hostClassLoader():ClassLoader=javaClass.classLoader}
abstract class BaseFeature {
 abstract fun featureId():String;abstract fun name():String
 fun install(c:FeatureContext){onFeatureInit(c);onFeatureInstall(c)};fun destroy(c:FeatureContext){onFeatureDestroy(c)}
 protected open fun onFeatureInit(c:FeatureContext){};protected abstract fun onFeatureInstall(c:FeatureContext);protected open fun onFeatureDestroy(c:FeatureContext){}
 protected fun registerSettingsProvider(p:Any){};protected fun <T> subscribe(c:Class<T>,handler:(T)->Unit){};protected fun logError(m:String,t:Throwable?){}
}
object DexInstallScheduler {
 enum class Stage{BRIDGE,WARMUP};val tasks=LinkedHashMap<String,()->Boolean>();var installed=0
 fun schedule(key:String,label:String=key,stage:Stage=Stage.BRIDGE,priority:Int=0,installer:()->Boolean){tasks[key]=installer}
 fun drain(){val list=tasks.toMap();tasks.clear();list.forEach{(_,task)->if(task())installed++}}
 @JvmStatic fun rethrowIfCancelled(f:Throwable){var t:Throwable?=f;while(t!=null){if(t is java.util.concurrent.CancellationException)throw t;t=t.cause}}
}
class HookRegistry private constructor(){
 val hooks=ArrayList<XC_MethodHook.Unhook>();var failAt=0;var calls=0
 fun hook(m:Method,c:XC_MethodHook):XC_MethodHook.Unhook {calls++;if(calls==failAt)throw IllegalStateException("hook failure");return XC_MethodHook.Unhook(m,c).also{hooks+=it}}
 fun unhook(h:XC_MethodHook.Unhook?){h?.unhook();hooks.remove(h)}
 fun invoke(m:Method,r:Any?,args:Array<Any?>):Any? {
 val p=XC_MethodHook.MethodHookParam();p.method=m;p.thisObject=r;p.args=args
 val selected=hooks.filter{it.active&&it.method==m};selected.forEach{it.callback.callBefore(p)}
 if(!p.early)try{p.result=m.invoke(r,*p.args)}catch(f:Throwable){p.throwable=f.cause?:f}
 selected.reversed().forEach{it.callback.callAfter(p)};p.throwable?.let{throw it};return p.result
 }
 companion object{private val instance=HookRegistry();@JvmStatic fun get()=instance}
}
''',
'dev/yoo/hooks/api/core/WeChatApis.kt': '''package dev.yoo.hooks.api.core
object WeChatApis {var activity:android.app.Activity?=null;@JvmStatic fun currentActivity()=Current();class Current {fun currentActivity()=activity}}
''',
'dev/yoo/ui/miuix/VoiceForwardMiuixDialog.kt': '''package dev.yoo.ui.miuix
object VoiceForwardMiuixDialog {
 interface DialogHandle {fun close();fun isShowing():Boolean}
 var fail=false;var selected:((Int)->Unit)?=null;var latest:DialogHandle?=null;var activity:android.app.Activity?=null
 fun showChoices(activity:android.app.Activity,title:String,summary:String,choices:List<Pair<String,String>>,onSelected:(Int)->Unit,onDismiss:()->Unit):DialogHandle {
 if(fail)throw IllegalStateException("show failure");this.activity=activity;selected=onSelected
 return object:DialogHandle{var open=true;override fun close(){if(open){open=false;onDismiss()}};override fun isShowing()=open}.also{latest=it}
 }
 fun select(index:Int){val callback=selected;latest?.close();activity!!.window.decorView.postOnAnimation{callback?.invoke(index)}}
}
''',
'dev/yoo/dexkit/TestLocators.kt': '''package dev.yoo.dexkit
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.compat.GameEmojiContract
import dev.yoo.compat.StatusTextContract
import java.lang.reflect.*
object GameEmojiLocator {
 data class Binding(val key:String,val method:Method,val manager:Method,val layout:GameEmojiContract.Layout,val task:Method?=fixtures.SendService::class.java.getDeclaredMethod("task",String::class.java,com.tencent.mm.storage.emotion.EmojiInfo::class.java,com.tencent.mm.storage.f9::class.java,com.tencent.mm.plugin.msg.MsgIdTalker::class.java,fixtures.Extra::class.java,Integer.TYPE)) {
 fun nativeResult(game:Int,value:Int):Any?=layout.copyNativeResult(fixtures.NativeEmojis.result(game,value),game,value)
 }
 var runtime="runtime-a";var available=true
 fun key(c:FeatureContext)=runtime
 fun resolve(c:FeatureContext,key:String):Binding?{if(!available)return null;val s=fixtures.SendService::class.java
 return Binding(key,s.getDeclaredMethod("send",String::class.java,com.tencent.mm.storage.emotion.EmojiInfo::class.java,com.tencent.mm.storage.f9::class.java,com.tencent.mm.plugin.msg.MsgIdTalker::class.java,fixtures.Extra::class.java,Integer.TYPE),
 s.getDeclaredMethod("manager",android.content.Context::class.java,String::class.java,String::class.java,com.tencent.mm.plugin.msg.MsgIdTalker::class.java,Integer.TYPE),GameEmojiContract.layout(com.tencent.mm.storage.emotion.EmojiInfo::class.java,c.hostClassLoader()))}
}
object StatusTextLocator {
 data class Binding(val key:String,val method:Method,val owner:Field,val limit:Field,val editor:Field,val customEditor:Field)
 var runtime="runtime-a";var available=true
 fun key(c:FeatureContext)=runtime
 fun resolve(c:FeatureContext,key:String):Binding?{if(!available)return null;val w=com.tencent.mm.plugin.textstatus.ui.k6::class.java;val a=com.tencent.mm.plugin.textstatus.ui.TextStatusDoWhatActivityV2::class.java
 return Binding(key,w.getDeclaredMethod("afterTextChanged",android.text.Editable::class.java),w.getDeclaredField("owner"),a.getDeclaredField("limit"),a.getDeclaredField("editor"),a.getDeclaredField("custom"))}
}
''',
}
