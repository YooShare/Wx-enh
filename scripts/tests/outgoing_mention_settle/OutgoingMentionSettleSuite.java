package outgoingmentionsettle;

import android.os.Handler;
import android.os.Looper;
import bshrs.Bridge;
import dev.yoo.hooks.api.contact.WeChatAccountApi;
import dev.yoo.hooks.api.core.WeChatApis;
import dev.yoo.hooks.api.message.MessageSourceReader;
import dev.yoo.hooks.api.message.WeChatMessageStoreApi;
import dev.yoo.hooks.api.model.WeChatMessage;
import dev.yoo.hooks.api.runtime.WeChatDatabaseApi;
import dev.yoo.hooks.core.FeatureContext;
import dev.yoo.hooks.items.script.ScriptMessageBean;
import dev.yoo.hooks.items.script.ScriptMessageHook;
import dev.yoo.hooks.items.script.ScriptPluginRuntime;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import dev.yoo.utils.HLog;
import me.yun.bsh.rust.BshEngine;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/** Complete production Hook -> original capture/prepare -> actual Store/Reader/model/bean -> Rust JNI. */
public final class OutgoingMentionSettleSuite {
    private static final String ROOM="synthetic_room@chatroom", SELF="synthetic_self", OTHER="synthetic_member";
    private static final String INCOMPLETE="<msgsource><membercount>2</membercount></msgsource>";
    private static final long CREATED=1_900_000_000_000L;
    private static final int WAIT_SECONDS=20;
    private static int assertions, groups, finiteCases, producerEmits;
    private static String callbackSource;
    private static ThreadPoolExecutor worker;
    private static final ExecutorService TIMER=Executors.newSingleThreadExecutor(r -> new Thread(r,"synthetic-main-timer"));
    private static final ExecutorService PRODUCER=Executors.newSingleThreadExecutor(r -> new Thread(r,"synthetic-db-producer"));

    private static void require(boolean condition,String label) {
        assertions++;
        if(!condition) throw new AssertionError(label); // Labels only: never print row/body/ID/XML/URL.
    }
    private static void equal(Object expected,Object actual,String label) {
        require(Objects.equals(expected,actual),label);
    }
    private static void identity(Object expected,Object actual,String label) {
        require(expected==actual,label);
    }
    private static <T> T await(Future<T> future) throws Exception {
        try { return future.get(WAIT_SECONDS,TimeUnit.SECONDS); }
        catch(ExecutionException error) {
            Throwable cause=error.getCause();
            if(cause instanceof Error) throw (Error)cause;
            if(cause instanceof Exception) throw (Exception)cause;
            throw new AssertionError("Synthetic task failed");
        }
    }
    private static void onTimer(Runnable runnable) throws Exception {
        await(TIMER.submit(runnable));
    }
    private static void advance(long delta) throws Exception {
        onTimer(() -> Handler.advanceBy(delta));
    }
    private static void barrier() throws Exception {
        // Serial executor completion signal, never activeCount/queue-is-empty polling.
        await(worker.submit(() -> {}));
    }
    private static String source(String users) {
        return "<msgsource><atuserlist><![CDATA["+users+"]]></atuserlist></msgsource>";
    }
    private static byte[] blob(String source) {
        byte[] bytes=source.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(10+bytes.length).put((byte)'{').putShort((short)0)
                .putInt(7).putShort((short)bytes.length).put(bytes).put((byte)'}').array();
    }
    private static WeChatMessage message(String source,int send,String text,int type,String room,long id,long time) {
        return new WeChatMessage(id,0L,type,6,send,time,room,text,"synthetic-image","synthetic-reserved",
                "synthetic-translation",19,source,SELF);
    }
    private static WeChatMessage outgoing() {
        return message(INCOMPLETE,1,"synthetic command @member\u2005",1,ROOM,701,CREATED);
    }
    private static WeChatMessage replaceSource(WeChatMessage m,String source) {
        return new WeChatMessage(m.msgId,m.msgSvrId,m.type,m.status,m.isSend,m.createTime,m.talker,m.content,
                m.imagePath,m.reserved,m.translatedContent,m.flag,source,m.selfWxId);
    }
    private static void preserved(WeChatMessage initial,WeChatMessage delivered) {
        equal(initial.msgId,delivered.msgId,"local identity preserved");
        equal(initial.msgSvrId,delivered.msgSvrId,"server identity snapshot preserved");
        equal(initial.type,delivered.type,"type preserved");
        equal(initial.status,delivered.status,"status snapshot preserved");
        equal(initial.isSend,delivered.isSend,"direction preserved");
        equal(initial.createTime,delivered.createTime,"time preserved");
        equal(initial.talker,delivered.talker,"conversation preserved");
        equal(initial.content,delivered.content,"content preserved");
        equal(initial.imagePath,delivered.imagePath,"image snapshot preserved");
        equal(initial.reserved,delivered.reserved,"reserved snapshot preserved");
        equal(initial.translatedContent,delivered.translatedContent,"translation snapshot preserved");
        equal(initial.flag,delivered.flag,"flag preserved");
        equal(initial.selfWxId,delivered.selfWxId,"account snapshot preserved");
    }

    public static final class Record {
        final String plugin,thread,source;
        final ScriptMessageBean bean;
        final List<?> nativeAt;
        final boolean uiThread;
        Record(String plugin,ScriptMessageBean bean,List<?> at,String source) {
            this.plugin=plugin;this.bean=bean;this.nativeAt=List.copyOf(at);this.source=source;
            this.thread=Thread.currentThread().getName();this.uiThread=Bridge.isUiThread();
        }
    }
    public static final class Sink {
        private final String plugin;
        private final List<Record> records;
        Sink(String plugin,List<Record> records) { this.plugin=plugin;this.records=records; }
        public void record(Object bean,Object at,Object source) {
            if(!(bean instanceof ScriptMessageBean) || !(at instanceof List<?>) || !(source instanceof String))
                throw new AssertionError("Native callback did not retain production bean/getter types");
            records.add(new Record(plugin,(ScriptMessageBean)bean,(List<?>)at,(String)source));
        }
    }
    private static final class Hold implements AutoCloseable {
        private final CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
        private final Future<?> task;
        Hold() throws Exception {
            task=worker.submit(() -> {
                started.countDown();
                try {
                    if(!release.await(WAIT_SECONDS,TimeUnit.SECONDS)) throw new AssertionError("Worker fixture gate timed out");
                } catch(InterruptedException error) {
                    Thread.currentThread().interrupt();throw new AssertionError("Worker fixture gate interrupted");
                }
            });
            require(started.await(WAIT_SECONDS,TimeUnit.SECONDS),"Actual dispatch worker entered fixture gate");
        }
        public void close() throws Exception { release.countDown();await(task); }
    }
    private static final class Emission implements AutoCloseable {
        private final Hold hold;
        final ScriptMessageBean captured;
        Emission(Hold hold,ScriptMessageBean captured) { this.hold=hold;this.captured=captured; }
        public void close() throws Exception { hold.close(); }
    }

    /** Inspect only compiler-created closure fields, without substituting/calling the captured task. */
    private static ScriptMessageBean capturedBean(Object value,WeChatMessage initial,int depth,Set<Object> seen) throws Exception {
        if(value instanceof ScriptMessageBean) {
            ScriptMessageBean bean=(ScriptMessageBean)value;
            return bean.getStoredMessage()==initial?bean:null;
        }
        if(value==null || depth==0 || !seen.add(value)) return null;
        String name=value.getClass().getName();
        if(!name.startsWith("dev.yoo.hooks.items.script.") && !name.startsWith("kotlin.jvm.internal.Ref$")) return null;
        for(Field field:value.getClass().getDeclaredFields()) {
            if(Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
            field.setAccessible(true);
            ScriptMessageBean bean=capturedBean(field.get(value),initial,depth-1,seen);
            if(bean!=null) return bean;
        }
        return null;
    }
    private static ScriptMessageBean capturedBean(WeChatMessage initial) throws Exception {
        List<Object> roots=new ArrayList<>(Handler.pendingForFixture());
        roots.addAll(worker.getQueue());
        for(Object root:roots) {
            ScriptMessageBean bean=capturedBean(root,initial,8,Collections.newSetFromMap(new IdentityHashMap<>()));
            if(bean!=null) return bean;
        }
        return null;
    }

    private static final class Session implements AutoCloseable {
        final WeChatDatabaseApi db=new WeChatDatabaseApi();
        final WeChatAccountApi account=new WeChatAccountApi();
        final List<Record> records=new CopyOnWriteArrayList<>();
        final List<RustScriptInterpreter> engines=new ArrayList<>();
        int storeLogs;
        Session(int pluginCount) throws Exception {
            finiteCases++;
            ScriptMessageHook.INSTANCE.clearPendingMessages();barrier();
            ScriptPluginRuntime.fixtureClear();Handler.resetForFixture();
            WeChatApis.fixtureStore=new WeChatMessageStoreApi(db,account,ignored -> storeLogs++);
            for(int i=0;i<pluginCount;i++) {
                RustScriptInterpreter engine=new RustScriptInterpreter();engines.add(engine);
                engine.addClassLoader(OutgoingMentionSettleSuite.class.getClassLoader());
                engine.set("sink",new Sink("synthetic-plugin-"+i,records));
                engine.eval(callbackSource);
                require(engine.methods().contains("onHandleMsg"),"JNI method inventory declares actual callback");
                ScriptPluginRuntime.fixtureAdd("synthetic-plugin-"+i,engine);
            }
        }
        void row(WeChatMessage initial,String storedSource) {
            WeChatDatabaseApi.Spec spec=new WeChatDatabaseApi.Spec();
            spec.boundId=initial.msgId;spec.boundTalker=initial.talker;
            // Frozen 8-column identity matches the initial snapshot. Only source may become richer.
            spec.values=new Object[]{initial.msgId,initial.msgSvrId,initial.type,initial.isSend,
                    initial.createTime,initial.talker,initial.content,blob(storedSource)};
            db.spec=spec;
        }
        Emission emit(WeChatMessage initial) throws Exception {
            Hold hold=new Hold();boolean succeeded=false;
            try {
                int beforeQueries=db.calls.size(),beforeCallbacks=records.size();
                await(PRODUCER.submit(() -> {
                    require(!Bridge.isUiThread(),"Producer is a real non-UI Java thread");
                    WeChatApis.fixtureChanges.emit(initial); // Actual Hook subscription; no direct helper call.
                    equal(beforeQueries,db.calls.size(),"Every producer emit performs zero source queries");
                    equal(beforeCallbacks,records.size(),"Every producer emit performs zero callbacks");
                    producerEmits++;
                }));
                ScriptMessageBean bean=capturedBean(initial);
                succeeded=true;return new Emission(hold,bean);
            } finally { if(!succeeded)hold.close(); }
        }
        void oneRead() {
            equal(1,db.calls.size(),"Exactly one source read per captured event");
            WeChatDatabaseApi.Call call=db.calls.get(0);
            equal("internal",call.origin,"Read originates in actual Store enrichment");
            require(!call.reflectedInternal,"No fixture KavaReflector path invoked");
            equal(List.of(Long.toString(db.spec.boundId),db.spec.boundTalker),call.args,"Both identity values bound");
            equal("YooScriptMessage",call.thread,"Source read runs on actual Hook worker");
            require(!call.uiThread,"Source read never runs on timer/main");
            WeChatDatabaseApi.SyntheticCursor cursor=call.cursor;
            require(cursor!=null,"Actual query receives fresh Cursor");
            equal(1,cursor.columnReads,"Actual query reads column names");
            equal(1,cursor.firstMoves,"Actual query moves to first row");
            equal(1,cursor.nextMoves,"Actual query finishes its sole row");
            equal(8,cursor.typeGets,"Actual cursorValue reads all eight types");
            equal(255,cursor.typeMask,"All eight real column paths exercised");
            equal(1,cursor.blobGets,"Actual cursorValue invokes getBlob");
            equal(128,cursor.blobMask,"BLOB getter reads exact source column");
            equal(5,cursor.longGets,"Five numeric identity columns read");
            equal(2,cursor.stringGets,"Two textual identity columns read");
            require(cursor.closed && cursor.closeCalls==1,"Fresh Cursor closed exactly once");
            equal(1,db.maxParallel,"Enrichment remains serial");
        }
        void clean() {
            equal(List.of(),db.violations,"No query/table/scalar boundary violations");
            equal(0,db.bottomLogs,"No cursor errors swallowed as empty data");
            equal(0,storeLogs,"No Store error logs");
            equal(0,HLog.fixtureErrors(),"No Hook/runtime error logs");
            equal(0,ScriptPluginRuntime.fixtureReports(),"No plugin error logs");
            for(Record record:records) {
                equal("YooScriptMessage",record.thread,"Actual JNI callback remains on existing dispatch worker");
                require(!record.uiThread,"JNI callback never runs on timer/main");
                equal(record.bean.getAtUserList(),record.nativeAt,"Native getters observe production mention list");
                equal(record.bean.getMsgSource(),record.source,"Native source getter agrees with production bean");
            }
            for(RustScriptInterpreter engine:engines) {
                require(engine.get("__yoo_msg_info")==null,"Actual capture cleans reserved callback binding");
            }
        }
        public void close() throws Exception {
            ScriptMessageHook.INSTANCE.clearPendingMessages();barrier();
            ScriptPluginRuntime.fixtureClear();WeChatApis.fixtureStore=null;
            for(RustScriptInterpreter engine:engines)engine.close();
            Handler.resetForFixture();
        }
    }

    private static void lateTextSharedSnapshot() throws Exception {
        groups++;
        try(Session s=new Session(2)) {
            WeChatMessage initial=outgoing();s.row(initial,INCOMPLETE);
            byte[] old=(byte[])s.db.spec.values[7],oldBefore=old.clone();
            equal(List.of(),WeChatMessage.parseAtUserList(MessageSourceReader.fromLvBuffer(old)),
                    "Initial raw BLOB also lacks a mention list");
            ScriptMessageBean captured;
            try(Emission e=s.emit(initial)) {
                captured=e.captured;require(captured!=null,"Full Hook captured the actual initial bean");
                identity(initial,captured.getStoredMessage(),"Initial capture retains frozen model");
                equal(List.of(),captured.getAtUserList(),"Initial bean has no list");
                equal(List.of(1500L),Handler.delaysForFixture(),"Exactly one production settle timer");
                advance(1499);
                equal(0,s.records.size(),"No callback at virtual 1499ms");
                equal(0,s.db.calls.size(),"No query at virtual 1499ms");
                // Same row identity: the independent database mutation changes only the BLOB.
                s.db.spec.values[7]=blob(source(OTHER));
                advance(1);
                require(Handler.wasMainLikeForFixture(),"Due timer executed on declared main-like thread");
                equal(0,s.records.size(),"Main-like timer only enqueues, never invokes JNI");
                equal(0,s.db.calls.size(),"Main-like timer only enqueues, never queries");
                equal(0,Handler.pendingForFixture().size(),"Single timer consumed");
            }
            barrier();
            equal(2,s.records.size(),"One actual JNI callback per captured live plugin");
            equal(Set.of("synthetic-plugin-0","synthetic-plugin-1"),
                    Set.of(s.records.get(0).plugin,s.records.get(1).plugin),"Both captured plugins invoked");
            ScriptMessageBean delivered=s.records.get(0).bean;
            identity(delivered,s.records.get(1).bean,"Plugins share one prepared bean");
            require(delivered!=captured,"Actual prepare substitutes richer source snapshot");
            equal(List.of(OTHER),s.records.get(0).nativeAt,"Rust JNI getter receives persisted one-member list");
            equal(source(OTHER),delivered.msgSource,"Public WA source field agrees");
            equal("message_db",delivered.getSource(),"Existing event source selector remains unchanged");
            preserved(initial,(WeChatMessage)delivered.getStoredMessage());
            equal(INCOMPLETE,captured.getMsgSource(),"Original captured source remains unchanged");
            equal(List.of(),captured.getAtUserList(),"Original captured list remains unchanged");
            require(Arrays.equals(oldBefore,old),"Earlier BLOB remains immutable");
            s.oneRead();
            try(Emission ignored=s.emit(replaceSource(initial,source(OTHER)))) {}
            barrier();advance(3000);barrier();
            equal(2,s.records.size(),"Later complete stable-ID update is not a new callback");
            equal(1,s.db.calls.size(),"Later complete update does not requery");
            equal(List.of(1500L),Handler.delaysForFixture(),"Later complete update does not reschedule");
            s.clean();
        }
    }

    private static void lateAppAndShard() throws Exception {
        groups++;
        try(Session s=new Session(1)) {
            WeChatMessage initial=message(INCOMPLETE,1,
                    "<msg><appmsg><title>synthetic \uFF20member\u2005</title><type>5</type></appmsg></msg>",
                    49,ROOM,702,CREATED);
            s.row(initial,INCOMPLETE);s.db.spec.table="message_synthetic";
            try(Emission e=s.emit(initial)) {
                require(e.captured!=null,"Actual App bean captured");
                advance(1499);equal(0,s.db.calls.size(),"App fullwidth marker remains deferred");
                s.db.spec.values[7]=blob(source(OTHER));advance(1);
                equal(0,s.db.calls.size(),"App timer does not query on main-like thread");
            }
            barrier();equal(1,s.records.size(),"App dispatch occurs once");
            equal(List.of(OTHER),s.records.get(0).nativeAt,"App path reaches actual JNI enriched list");
            preserved(initial,(WeChatMessage)s.records.get(0).bean.getStoredMessage());
            require(s.db.calls.get(0).sql.contains("`message_synthetic`"),"Actual mapped talker table used");
            s.oneRead();s.clean();
        }
    }

    private static void authoritativeSourceAndIncomingControls() throws Exception {
        groups++;
        List<WeChatMessage> controls=List.of(
                message(source(SELF),0,OTHER+":\nsynthetic @self\u2005",1,ROOM,710,CREATED),
                message(source(OTHER),1,"synthetic @member\u2005",1,ROOM,711,CREATED),
                message(source("notify@all"),1,"synthetic @all\u2005",1,ROOM,712,CREATED),
                message("<msgsource><atall>1</atall></msgsource>",1,"synthetic @all\u2005",1,ROOM,713,CREATED),
                message("<msgsource><announcement>announcement@all</announcement></msgsource>",1,"synthetic @all\u2005",1,ROOM,714,CREATED),
                message("<msgsource><atuserlist/></msgsource>",1,"synthetic @member\u2005",1,ROOM,715,CREATED));
        for(WeChatMessage initial:controls)try(Session s=new Session(1)) {
            s.row(initial,source(OTHER));ScriptMessageBean captured;
            try(Emission e=s.emit(initial)) {
                captured=e.captured;require(captured!=null,"Control uses actual Hook captured bean");
                equal(List.of(),Handler.delaysForFixture(),"Incoming/known/all/announcement/explicit-empty is not delayed");
            }
            barrier();equal(1,s.records.size(),"Unchanged control is immediately dispatched once");
            identity(captured,s.records.get(0).bean,"Authoritative source/incoming retains actual original bean");
            identity(initial,s.records.get(0).bean.getStoredMessage(),"Authoritative model identity retained");
            equal(0,s.db.calls.size(),"Working incoming and authoritative sources never query");
            equal(captured.getAtUserList(),s.records.get(0).nativeAt,"Native callback preserves authoritative list including empty");
            s.clean();
        }
    }

    private static void ineligibleScopeControls() throws Exception {
        groups++;
        List<WeChatMessage> controls=List.of(
                message(INCOMPLETE,1,"synthetic plain text",1,ROOM,721,CREATED),
                message(INCOMPLETE,1,"synthetic @member",1,"synthetic_friend",722,CREATED),
                message(INCOMPLETE,1,"synthetic @member",1,ROOM,0,CREATED),
                message(INCOMPLETE,1,"synthetic @member",1,ROOM,723,0),
                message(INCOMPLETE,1,"synthetic @member",3,ROOM,724,CREATED));
        for(WeChatMessage initial:controls)try(Session s=new Session(1)) {
            s.row(initial,source(OTHER));ScriptMessageBean captured;
            try(Emission e=s.emit(initial)) {
                captured=e.captured;require(captured!=null,"Ineligible control still uses production capture");
                equal(List.of(),Handler.delaysForFixture(),"No timer outside visible-at/group/positive-id-time/text-app scope");
            }
            barrier();equal(1,s.records.size(),"Ineligible control dispatches normally");
            identity(captured,s.records.get(0).bean,"Ineligible original bean unchanged");
            equal(0,s.db.calls.size(),"No source query outside eligibility scope");s.clean();
        }
    }

    private static void manualTypedMarkerHasNoMembership() throws Exception {
        groups++;
        try(Session s=new Session(1)) {
            WeChatMessage initial=outgoing();s.row(initial,INCOMPLETE);ScriptMessageBean captured;
            try(Emission e=s.emit(initial)) {
                captured=e.captured;require(captured!=null,"Typed marker captured");
                advance(1499);equal(0,s.records.size(),"Typed marker also respects soft wait");
                advance(1);equal(0,s.db.calls.size(),"Typed marker timer only enqueues");
            }
            barrier();equal(1,s.records.size(),"Legal manually typed marker receives one callback");
            identity(captured,s.records.get(0).bean,"No membership keeps exact original bean");
            equal(List.of(),s.records.get(0).nativeAt,"Visible nickname never fabricates mention membership");
            identity(initial,s.records.get(0).bean.getStoredMessage(),"Original no-membership model retained");
            advance(20_000);barrier();
            equal(1,s.records.size(),"Manual marker never retried or replayed");
            equal(List.of(1500L),Handler.delaysForFixture(),"Manual marker gets at most one wait");
            s.oneRead();s.clean();
        }
    }

    private static void dataAfterWindowIsNotGuaranteed() throws Exception {
        groups++;
        try(Session s=new Session(1)) {
            WeChatMessage initial=outgoing();s.row(initial,INCOMPLETE);ScriptMessageBean captured;
            try(Emission e=s.emit(initial)) { captured=e.captured;advance(1500); }
            barrier();equal(1,s.records.size(),"No data at window produces exactly one callback");
            identity(captured,s.records.get(0).bean,"Empty-at-window keeps original bean");
            equal(List.of(),s.records.get(0).nativeAt,"No list is reported before data is available");
            s.db.spec.values[7]=blob(source(OTHER));advance(20_000);barrier();
            try(Emission ignored=s.emit(replaceSource(initial,source(OTHER)))) {}
            barrier();
            equal(1,s.records.size(),"Later data and stable-ID update do not replay earlier callback");
            equal(List.of(),s.records.get(0).nativeAt,"Already delivered bean remains frozen");
            equal(List.of(1500L),Handler.delaysForFixture(),"No retry timer after soft window");
            s.oneRead();s.clean();
        }
    }

    private static void clearCancelsTimerAndDequeuedTask() throws Exception {
        groups++;
        for(boolean dequeued:List.of(false,true))try(Session s=new Session(1)) {
            WeChatMessage initial=outgoing();s.row(initial,source(OTHER));
            try(Emission e=s.emit(initial)) {
                require(e.captured!=null,"Cancellation starts with production captured task");
                Runnable late=null;
                if(dequeued) late=await(TIMER.submit(() -> Handler.dequeueDueForFixture(1500)));
                ScriptMessageHook.INSTANCE.clearPendingMessages();
                equal(0,Handler.pendingForFixture().size(),"Clear removes pending timers");
                if(dequeued) { Runnable task=late;onTimer(task); }
                else { equal(1,Handler.removedForFixture(),"Clear invokes Handler cancellation");advance(1500); }
                equal(0,s.db.calls.size(),"Canceled or late-dequeued task never queries on timer");
            }
            barrier();equal(0,s.records.size(),"Canceled or stale-generation task never invokes JNI");
            equal(0,s.db.calls.size(),"Canceled or stale-generation task never reaches Store");s.clean();
        }
    }

    private static void mismatchedIdentityRetainsSnapshot() throws Exception {
        groups++;
        try(Session s=new Session(1)) {
            WeChatMessage initial=outgoing();s.row(initial,source(OTHER));
            s.db.spec.values[4]=initial.createTime+1;ScriptMessageBean captured;
            try(Emission e=s.emit(initial)) { captured=e.captured;advance(1500); }
            barrier();equal(1,s.records.size(),"Mismatched same-ID row still dispatches once");
            identity(captured,s.records.get(0).bean,"Strong identity mismatch rejects richer source");
            equal(List.of(),s.records.get(0).nativeAt,"Same-ID alone cannot invent source membership");
            s.oneRead();s.clean();
        }
    }

    public static void main(String[] args) throws Exception {
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        callbackSource=Files.readString(Path.of(args[1]),StandardCharsets.UTF_8);
        Field executor=ScriptMessageHook.class.getDeclaredField("dispatchExecutor");executor.setAccessible(true);
        worker=(ThreadPoolExecutor)executor.get(null);
        onTimer(() -> {
            Looper.bindMainThreadForFixture();
            require(Bridge.isUiThread(),"Actual Bridge recognizes declared synthetic main-like timer thread");
            identity(Thread.currentThread(),Looper.getMainLooper().getThread(),"Synthetic Looper thread declared");
        });
        try {
            require(ScriptMessageHook.INSTANCE.install(new FeatureContext()),"Install complete actual Hook against synthetic changes");
            lateTextSharedSnapshot();lateAppAndShard();authoritativeSourceAndIncomingControls();ineligibleScopeControls();
            manualTypedMarkerHasNoMembership();dataAfterWindowIsNotGuaranteed();clearCancelsTimerAndDequeuedTask();
            mismatchedIdentityRetainsSnapshot();
            equal(8,groups,"Finite representative group count");
            equal(18,finiteCases,"Finite synthetic case count");
        } finally {
            ScriptMessageHook.INSTANCE.clearPendingMessages();barrier();ScriptPluginRuntime.fixtureClear();
            TIMER.shutdownNow();PRODUCER.shutdownNow();worker.shutdownNow();
            require(TIMER.awaitTermination(3,TimeUnit.SECONDS),"Timer executor terminates");
            require(PRODUCER.awaitTermination(3,TimeUnit.SECONDS),"Producer executor terminates");
            require(worker.awaitTermination(3,TimeUnit.SECONDS),"Actual Hook dispatch executor terminates");
        }
        System.out.println("PASS outgoing-mention-settle groups="+groups+" finiteCases="+finiteCases
                +" assertions="+assertions+" producerEmits="+producerEmits
                +" callbackThread=YooScriptMessage timerMainLike=true");
    }
}
