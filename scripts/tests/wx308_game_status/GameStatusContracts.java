import dev.yoo.compat.GameEmojiContract;
import dev.yoo.compat.GameEmojiSendToken;
import dev.yoo.compat.StatusTextContract;
import dev.yoo.utils.KavaReflector;
import com.tencent.mm.storage.emotion.EmojiInfo;
import com.tencent.mm.plugin.textstatus.ui.TextStatusDoWhatActivityV2;
import java.lang.reflect.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class GameStatusContracts {
    private static int assertions;
    private static void check(boolean value,String message) { assertions++; if(!value)throw new AssertionError(message); }
    public static EmojiInfo nativeResult(int game,int value) {
        GameEmojiContract.Result r=GameEmojiContract.result(game,value);EmojiInfo e=new EmojiInfo();
        e.field_catalog=game==1?49:50;e.field_md5=r.md5;e.field_name=r.name;e.field_groupId="native-group-"+game;
        e.field_content="<gameext type=\""+game+"\" content=\""+(game==1?value:value+3)+"\" ></gameext>";
        e.field_size=3000+game*100+value;e.field_svrid="native-server";e.field_source=7;e.field_reserved3=8;e.field_reserved4=9;
        e.field_thumbUrl="native-thumb";e.field_designerID="native-designer";return e;
    }
    public static void main(String[] args)throws Exception {
        ClassLoader loader=GameStatusContracts.class.getClassLoader();
        GameEmojiContract.Layout layout=GameEmojiContract.layout(EmojiInfo.class,loader);check(layout!=null,"complete typed layout");
        KavaReflector.wrongField=true;check(GameEmojiContract.layout(EmojiInfo.class,loader)==null,"long metadata field rejected");KavaReflector.wrongField=false;
        Method send=Sender.class.getDeclaredMethod("send",String.class,EmojiInfo.class,com.tencent.mm.storage.f9.class,
                com.tencent.mm.plugin.msg.MsgIdTalker.class,fixtures.Extra.class,int.class);
        check(GameEmojiContract.sendMethod(send),"six argument instance sender");
        check(!GameEmojiContract.sendMethod(Sender.class.getDeclaredMethod("decoy",String.class,EmojiInfo.class,int.class,int.class)),"short sender rejected");
        check(!GameEmojiContract.sendMethod(Sender.class.getDeclaredMethod("wrong",String.class,EmojiInfo.class,Object.class,
                com.tencent.mm.plugin.msg.MsgIdTalker.class,fixtures.Extra.class,int.class)),"message type mismatch");
        check(!GameEmojiContract.sendMethod(Sender.class.getDeclaredMethod("staticSend",String.class,EmojiInfo.class,com.tencent.mm.storage.f9.class,
                com.tencent.mm.plugin.msg.MsgIdTalker.class,fixtures.Extra.class,int.class)),"static sender rejected");
        for(int game:new int[]{1,2}) for(GameEmojiContract.Result result:GameEmojiContract.results(game)) {
            EmojiInfo source=nativeResult(game,result.value);check(layout.detect(source)==game,"native game catalog");
            EmojiInfo copy=(EmojiInfo)layout.copyNativeResult(source,game,result.value);
            check(copy!=null && copy!=source,"private replacement");
            for(Field field:EmojiInfo.class.getFields())if(!Modifier.isStatic(field.getModifiers()))check(field.get(copy).equals(field.get(source)),"exact native field snapshot: "+field.getName());
            check(copy.field_size==3000+game*100+result.value && copy.field_groupId.equals("native-group-"+game),"size and group ID come from native record");
            check(layout.detect(copy)==game,"replacement recognized");
            check(layout.copyNativeResult(source,game,0)==null && layout.copyNativeResult(source,game,game==1?4:7)==null,"out of range results rejected");
            check(layout.copyNativeResult(source,game,result.value==1?2:1)==null,"wrong native result identity rejected");
            KavaReflector.failField="field_content";
            check(layout.copyNativeResult(source,game,result.value)==null,"partial copy discarded on write failure");
            check(source.field_md5.equals(result.md5) && source.field_source==7,"source untouched after failure");KavaReflector.failField=null;
            EmojiInfo.failCopy=true;boolean threw=false;try{layout.copyNativeResult(source,game,result.value);}catch(Exception expected){threw=true;}
            check(threw && source.field_size==3000+game*100+result.value,"constructor failure leaves source intact");EmojiInfo.failCopy=false;
        }
        // Both APK manifest importers leave the result record's size at its zero default.
        // A result must not become usable only after native sending happens to measure it.
        for(int game:new int[]{1,2}) for(GameEmojiContract.Result result:GameEmojiContract.results(game)) {
            EmojiInfo source=nativeResult(game,result.value);source.field_size=0;
            EmojiInfo copy=(EmojiInfo)layout.copyNativeResult(source,game,result.value);
            check(copy!=null && copy!=source,"unmeasured built-in game result remains sendable: "+result.label);
            check(copy.field_size==0 && source.field_size==0,"preserve zero size for native resource preparation");
            check(copy.field_md5.equals(result.md5) && copy.field_content.equals(source.field_content),"cold result preserves certified identity");
            source.field_size=-1;
            check(layout.copyNativeResult(source,game,result.value)==null,"negative size still rejected");
        }
        EmojiInfo nonGame=new EmojiInfo();nonGame.field_catalog=50;nonGame.field_name="dice_party.png";nonGame.field_content="<x type=\"2\"/>";
        check(layout.detect(nonGame)==0,"prefix and arbitrary XML do not identify games");
        nonGame.field_name="dice_1.png";nonGame.field_catalog=17;check(layout.detect(nonGame)==0,"ordinary emoji catalog rejected");
        nonGame.field_catalog=50;nonGame.field_md5="514914788fc461e7205bf0b6ba496c49";check(layout.detect(nonGame)==0,"conflicting metadata rejected");
        nonGame.field_md5="";nonGame.field_content="<gameext type=\"1\" content=\"4\" ></gameext>";check(layout.detect(nonGame)==0,"invalid game XML result rejected");
        check(GameEmojiContract.identifierGame("9bd1281af3a31710a45b84d736363691")==1 && GameEmojiContract.identifierGame("08f223fa83f1ca34e143d1e580252c7c")==2,"base identifiers");
        check(GameEmojiContract.identifierGame("type=\"2\"")==0,"ordinary MD5 string rejected");
        check(GameEmojiContract.layout(EmojiInfo.class,new ClassLoader(null){})==null,"foreign loader rejected");
        Field owner=com.tencent.mm.plugin.textstatus.ui.k6.class.getDeclaredField("owner");
        Method watcher=com.tencent.mm.plugin.textstatus.ui.k6.class.getDeclaredMethod("afterTextChanged",android.text.Editable.class);
        Class<?> activity=TextStatusDoWhatActivityV2.class;
        Field limit=activity.getDeclaredField("limit"),editor=activity.getDeclaredField("editor"),custom=activity.getDeclaredField("custom");
        check(StatusTextContract.layout(watcher,owner,limit,editor,custom),"certified status-only layout");
        check(!StatusTextContract.layout(watcher,owner,activity.getDeclaredField("other"),editor,custom),"nonfinal unrelated int rejected");
        check(!StatusTextContract.layout(watcher,owner,activity.getDeclaredField("staticLimit"),editor,custom),"static limit rejected");
        check(!StatusTextContract.layout(watcher,owner,limit,custom,editor),"wrong editor types rejected");
        check(!StatusTextContract.watcher(Sender.class.getDeclaredMethod("afterTextChanged",android.text.Editable.class)),"non TextWatcher decoy rejected");
        check(StatusTextContract.EXPANDED_LIMIT==Integer.MAX_VALUE,"no arbitrary replacement text cap");
        GameEmojiSendToken<Object> cancel=new GameEmojiSendToken<>(new Object());cancel.cancel();check(cancel.claim()==null && cancel.peek()==null,"cancel releases and forbids replay");
        GameEmojiSendToken<Object> once=new GameEmojiSendToken<>(new Object());check(once.claim()!=null && once.claim()==null,"selection single shot");
        for(int i=0;i<50;i++) {
            GameEmojiSendToken<Object> race=new GameEmojiSendToken<>(new Object());AtomicInteger claimed=new AtomicInteger();CountDownLatch start=new CountDownLatch(1);
            Thread a=new Thread(()->{try{start.await();if(race.claim()!=null)claimed.incrementAndGet();}catch(Exception error){throw new AssertionError(error);}});
            Thread b=new Thread(()->{try{start.await();race.cancel();}catch(Exception error){throw new AssertionError(error);}});
            a.start();b.start();start.countDown();a.join();b.join();check(claimed.get()<=1 && !race.isPending(),"cancel/select race owns at most one replay");
        }
        System.out.println("Game/status Java contracts: "+assertions+" assertions passed");
    }
    public static class Sender {
        public void send(String to,EmojiInfo emoji,com.tencent.mm.storage.f9 msg,com.tencent.mm.plugin.msg.MsgIdTalker talker,fixtures.Extra extra,int flags){}
        public void decoy(String to,EmojiInfo emoji,int a,int b){}
        public void wrong(String to,EmojiInfo emoji,Object msg,com.tencent.mm.plugin.msg.MsgIdTalker talker,fixtures.Extra extra,int flags){}
        public static void staticSend(String to,EmojiInfo emoji,com.tencent.mm.storage.f9 msg,com.tencent.mm.plugin.msg.MsgIdTalker talker,fixtures.Extra extra,int flags){}
        public void afterTextChanged(android.text.Editable editable){}
    }
}
