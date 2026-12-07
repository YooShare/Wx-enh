import android.app.Activity
import android.app.View
import android.os.Handler
import dev.yoo.compat.GameEmojiContract
import dev.yoo.compat.StatusTextContract
import dev.yoo.dexkit.GameEmojiLocator
import dev.yoo.dexkit.StatusTextLocator
import dev.yoo.hooks.api.core.WeChatApis
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.hooks.items.gameemoji.GameEmojiFeature
import dev.yoo.hooks.items.gameemoji.GameEmojiSettings
import dev.yoo.hooks.items.statuslimit.StatusTextLimitFeature
import dev.yoo.hooks.items.statuslimit.StatusTextLimitSettings
import dev.yoo.preferences.YooStorage
import dev.yoo.ui.miuix.VoiceForwardMiuixDialog
import dev.yoo.utils.KavaReflector
import fixtures.SendService
import fixtures.NativeEmojis

private var assertions=0
private fun checkCase(ok:Boolean,why:String){assertions++;check(ok){why}}
private val hooks=HookRegistry.get()
private val context=FeatureContext(android.content.Context())
private val prefs=YooStorage.preferences(context.hostContext(),GameEmojiSettings.PREFS_NAME)
private fun reset(){
 hooks.hooks.toList().forEach(hooks::unhook);hooks.calls=0;hooks.failAt=0;DexInstallScheduler.tasks.clear()
 Handler.immediate.clear();Handler.delayed.clear();View.frames.clear();prefs.values.clear();VoiceForwardMiuixDialog.fail=false
 GameEmojiLocator.available=true;StatusTextLocator.available=true;GameEmojiLocator.runtime="runtime-a";StatusTextLocator.runtime="runtime-a"
 WeChatApis.activity=Activity();KavaReflector.failField=null;NativeEmojis.partiallyMeasured=false
}
private fun install():GameEmojiFeature {val f=GameEmojiFeature();f.install(context);DexInstallScheduler.drain();return f}
private fun methods()=GameEmojiLocator.resolve(context,GameEmojiLocator.key(context))!!
private fun send(service:SendService,game:Int=2)=hooks.invoke(methods().method,service,arrayOf("recipient",NativeEmojis.result(game,1),null,null,null,0))
private fun manager(service:SendService,game:Int=2)=hooks.invoke(methods().manager,service,arrayOf(WeChatApis.activity,"recipient",if(game==2)"08f223fa83f1ca34e143d1e580252c7c" else "9bd1281af3a31710a45b84d736363691",null,0))
private fun lastValue(service:SendService)= (service.last as com.tencent.mm.storage.emotion.EmojiInfo).field_content

fun main(){
 KavaReflector.delegate=KavaReflector.Invoker { m,r,a -> hooks.invoke(m,r,a) }
 reset();var feature=install();var service=SendService()
 checkCase(hooks.hooks.size==3,"legacy manager task all installed")
 send(service);checkCase(service.sends==1,"disabled keeps native send")
 prefs.values[GameEmojiSettings.KEY_FIXED_RESULT]=true;prefs.values[GameEmojiSettings.KEY_DICE_RESULT]=6
 send(service);checkCase(lastValue(service).contains("content=\"9\""),"fixed six direct legacy")
 prefs.values[GameEmojiSettings.KEY_RPS_RESULT]=3;send(service,1);checkCase(lastValue(service).contains("type=\"1\" content=\"3\""),"fixed rps paper")
 manager(service);checkCase(lastValue(service).contains("content=\"9\""),"manager native RNG cannot overwrite fixed result")
 service.useTask=true;val beforeTask=service.sends;manager(service)
 checkCase(service.sends==beforeTask && service.queued.field_content.contains("content=\"9\""),"task captures selected private result before async dispatch")
 Thread({ service.deliverTask() },"synthetic-native-task").apply{start();join()}
 checkCase(lastValue(service).contains("content=\"9\""),"new-thread async delivery keeps choice after caller TLS clears")
 val nonGame=NativeEmojis.result(2,1);nonGame.field_catalog=17;nonGame.field_name="ordinary.png"
 hooks.invoke(methods().method,service,arrayOf("recipient",nonGame,null,null,null,0));checkCase(service.last===nonGame,"non-game untouched")
 feature.destroy(context);checkCase(hooks.hooks.isEmpty(),"all handles released on unload")

 reset();prefs.values[GameEmojiSettings.KEY_PICK_BEFORE_SEND]=true;prefs.values[GameEmojiSettings.KEY_FIXED_RESULT]=true
 feature=install();service=SendService();send(service);Handler.drain()
 checkCase(service.sends==0,"picker intercepts original")
 val chosen=VoiceForwardMiuixDialog.selected!!;VoiceForwardMiuixDialog.select(4);View.advance()
 checkCase(service.sends==1 && lastValue(service).contains("content=\"8\""),"dismiss-before-selection still replays once; picker wins over fixed")
 chosen(4);View.advance();Handler.expire();checkCase(service.sends==1,"duplicate callbacks and dismissal cannot replay twice")
 checkCase(WeChatApis.activity!!.application.callbacks.isEmpty(),"selection unregisters owner lifecycle")
 feature.destroy(context)

 for(reason in listOf("cancel","destroy","unload","toggle","no-owner","show-failure","queued-unload")){
  reset();prefs.values[GameEmojiSettings.KEY_PICK_BEFORE_SEND]=true;feature=install();service=SendService()
  if(reason=="no-owner")WeChatApis.activity=null
  if(reason=="show-failure")VoiceForwardMiuixDialog.fail=true
  send(service)
  if(reason=="queued-unload")feature.destroy(context)
  Handler.drain()
  when(reason){
   "cancel"->{VoiceForwardMiuixDialog.latest!!.close();View.advance();View.advance()}
   "destroy"->WeChatApis.activity!!.destroy()
   "unload"->feature.destroy(context)
   "toggle"->{prefs.values[GameEmojiSettings.KEY_PICK_BEFORE_SEND]=false;VoiceForwardMiuixDialog.select(5);View.advance()}
  }
  Handler.expire();checkCase(service.sends==0,"$reason never sends")
  WeChatApis.activity?.let{checkCase(it.application.callbacks.isEmpty(),"$reason releases lifecycle")}
  feature.destroy(context)
 }

 reset();prefs.values[GameEmojiSettings.KEY_PICK_BEFORE_SEND]=true;feature=install();service=SendService();service.useTask=true
 manager(service);Handler.drain();VoiceForwardMiuixDialog.select(5);View.advance()
 checkCase(service.queued.field_content.contains("content=\"9\""),"manager selected six survives simulated randomization and task capture")
 checkCase(service.lastContext !is Activity,"pending manager releases Activity context in replay args")
 service.deliverTask();checkCase(service.sends==1,"only one async native task submitted")
 feature.destroy(context)

 reset();prefs.values[GameEmojiSettings.KEY_FIXED_RESULT]=true;feature=install();service=SendService();KavaReflector.failField="field_content"
 send(service);checkCase(service.sends==0,"failed native snapshot stops rather than sends mixed metadata")
 KavaReflector.failField=null;feature.destroy(context)
 reset();GameEmojiLocator.available=false;val count=DexInstallScheduler.installed;feature=install()
 checkCase(hooks.hooks.isEmpty() && DexInstallScheduler.installed==count,"unresolved target never marked installed")
 feature.destroy(context)
 reset();hooks.failAt=2;feature=install();checkCase(hooks.hooks.isEmpty(),"partial hook batch rolls back");feature.destroy(context)
 reset();prefs.values[GameEmojiSettings.KEY_FIXED_RESULT]=true;feature=install();service=SendService();GameEmojiLocator.runtime="runtime-b"
 val initial=hooks.hooks.map{it.method};send(service);checkCase(DexInstallScheduler.tasks.isNotEmpty(),"runtime change requests background rebind")
 DexInstallScheduler.drain();checkCase(hooks.hooks.size==3,"runtime rebind replaces handles without duplicates");feature.destroy(context)

 // A native registry can contain a mixture of measured and still-zero-size built-ins.
 // Model the reported warm subset, then require all nine choices in both modes/entrances.
 var resultPaths=0
 for(pick in listOf(false,true)) for(path in listOf("legacy","manager","task")) for(game in listOf(1,2)) {
  for(result in GameEmojiContract.results(game)) {
   reset();NativeEmojis.partiallyMeasured=true
   prefs.values[if(pick)GameEmojiSettings.KEY_PICK_BEFORE_SEND else GameEmojiSettings.KEY_FIXED_RESULT]=true
   prefs.values[if(game==2)GameEmojiSettings.KEY_DICE_RESULT else GameEmojiSettings.KEY_RPS_RESULT]=result.value
   feature=install();service=SendService();service.useTask=path=="task"
   if(path=="legacy")send(service,game) else manager(service,game)
   if(pick){
    Handler.drain();checkCase(service.sends==0 && service.queued==null,"$path selection does not send before choice")
    VoiceForwardMiuixDialog.select(result.value-1);View.advance()
   }
   if(path=="task"){
    checkCase(service.queued!=null && service.sends==0,"task accepts an unmeasured selected result before async dispatch")
    service.deliverTask()
   }
   checkCase(service.sends==1,"$path pick=$pick ${result.label} sends exactly once with a partially measured registry")
   val sent=service.last as com.tencent.mm.storage.emotion.EmojiInfo
   checkCase(sent.field_md5==result.md5 && sent.field_content.contains("content=\"${if(game==2)result.value+3 else result.value}\""),"requested result survives native randomization")
   checkCase(sent.field_size==(if(NativeEmojis.measured(game,result.value))3100+result.value else 0),"native size metadata retained without guessing resource byte counts")
   feature.destroy(context);resultPaths++
  }
 }
 checkCase(resultPaths==54,"nine results across both modes and all three certified entrances")
 println("Game result mixed-registry send paths: $resultPaths PASS")

 reset();val statusPrefs=YooStorage.preferences(context.hostContext(),StatusTextLimitSettings.PREFS_NAME);statusPrefs.values.clear()
 val status=StatusTextLimitFeature();status.install(context);DexInstallScheduler.drain()
 val sb=StatusTextLocator.resolve(context,StatusTextLocator.key(context))!!
 val owner=com.tencent.mm.plugin.textstatus.ui.TextStatusDoWhatActivityV2();val watcher=com.tencent.mm.plugin.textstatus.ui.k6(owner)
 hooks.invoke(sb.method,watcher,arrayOf(null));checkCase(watcher.observed==10,"disabled status limit remains ten")
 statusPrefs.values[StatusTextLimitSettings.KEY_ENABLE]=true
 hooks.invoke(sb.method,watcher,arrayOf(null));checkCase(watcher.observed==Int.MAX_VALUE,"only certified watcher sees expanded limit")
 checkCase(KavaReflector.readField(sb.limit,owner)==10 && owner.other==10,"native limit restored and unrelated int untouched")
 watcher.fail=true;try{hooks.invoke(sb.method,watcher,arrayOf(null))}catch(_:IllegalStateException){}
 checkCase(KavaReflector.readField(sb.limit,owner)==10,"host exception still restores field")
 watcher.fail=false;statusPrefs.values[StatusTextLimitSettings.KEY_ENABLE]=false
 hooks.invoke(sb.method,watcher,arrayOf(null));checkCase(watcher.observed==10,"switch off applies immediately")
 status.destroy(context);checkCase(hooks.hooks.isEmpty(),"status unload releases actual hook")
 reset();StatusTextLocator.available=false;val missing=StatusTextLimitFeature();val installedBefore=DexInstallScheduler.installed
 missing.install(context);DexInstallScheduler.drain();checkCase(hooks.hooks.isEmpty()&&DexInstallScheduler.installed==installedBefore,"missing status target is not installed");missing.destroy(context)
 println("Game/status production Kotlin runtime: $assertions assertions passed")
}
