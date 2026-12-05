#!/usr/bin/env python3
"""Offline JVM regression for the real SwipeQuoteInputFocus.kt (no Gradle).

Android View/window/IME/Handler, KavaReflector and ScriptSendButtonHook are explicit
linking fixtures below, not Android/ART implementations. The actual production
focus, footer search, cancellation and bounded retry logic is compiled unchanged.
No APK, host classes, network, database, sending, device UI or Gradle is used.
JAVA/JAVAC may contain wrapper arguments. Compiler jars must already be cached.
"""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/swipe_quote_focus'
PRODUCTION = ROOT / 'app/src/main/java/dev/yoo/feature/gesture/SwipeQuoteInputFocus.kt'

# Intentionally small boundary models. Do not treat their scheduling, visibility,
# Editable or served-editor answers as proof of Android/WeChat runtime behavior.
STUBS = {
    'android/graphics/Rect.java': 'package android.graphics; public final class Rect {}',
    'android/os/IBinder.java': 'package android.os; public interface IBinder {}',
    'android/os/Build.java': '''package android.os;
public final class Build { public static final class VERSION { public static int SDK_INT=34; } }
''',
    'android/text/Editable.java': 'package android.text; public interface Editable extends CharSequence {}',
    'android/os/Handler.java': '''package android.os;
import java.util.PriorityQueue;
public class Handler {
 private static final class Task implements Comparable<Task> {
  final Runnable callback; final long at, order;
  Task(Runnable r,long at,long order) { callback=r; this.at=at; this.order=order; }
  public int compareTo(Task t) { int c=Long.compare(at,t.at); return c!=0?c:Long.compare(order,t.order); }
 }
 private final PriorityQueue<Task> queue=new PriorityQueue<>();
 private long now, order; public int executed; public boolean accepting=true, throwOnPost;
 public boolean postDelayed(Runnable r,long delay) {
  if(throwOnPost) throw new IllegalStateException("Synthetic Handler enqueue failure");
  if(!accepting) return false;
  queue.add(new Task(r,now+delay,order++)); return true;
 }
 public void removeCallbacks(Runnable r) { queue.removeIf(t -> t.callback==r); }
 public int pendingCount() { return queue.size(); }
 public long now() { return now; }
 public Runnable peek() { return queue.element().callback; }
 public void runNext() {
  Task t=queue.remove(); now=t.at; executed++; t.callback.run();
 }
 public void drain() {
  int limit=40;
  while(!queue.isEmpty()) {
   if(--limit<0) throw new AssertionError("Unbounded callback chain");
   runNext();
  }
 }
}
''',
    'android/content/Context.java': '''package android.content;
import android.view.inputmethod.InputMethodManager;
public class Context {
 public final InputMethodManager imm=new InputMethodManager();
 public <T> T getSystemService(Class<T> type) {
  return type==InputMethodManager.class?type.cast(imm):null;
 }
}
''',
    'android/view/ViewParent.java': 'package android.view; public interface ViewParent {}',
    'android/view/WindowInsets.java': '''package android.view;
public final class WindowInsets {
 public boolean imeVisible;
 public WindowInsets(boolean visible) { imeVisible=visible; }
 public boolean isVisible(int mask) { return imeVisible; }
 public static final class Type { public static int ime() { return 8; } }
}
''',
    'android/view/View.java': '''package android.view;
import android.content.Context; import android.graphics.Rect; import android.os.IBinder;
public class View implements ViewParent {
 public static final int VISIBLE=0;
 private final Context context; private ViewParent parent;
 public boolean attached=true, shown=true, enabled=true, focusable=true;
 public boolean windowFocused=true, focused, globallyVisible=true, acceptFocus=true;
 public int width=240, height=64, windowVisibility=VISIBLE, requestFocusCalls, clickCalls;
 public IBinder token=new IBinder() {}, tokenOverride;
 public WindowInsets insets=new WindowInsets(false);
 public Runnable onRequestFocus;
 public View(Context context) { this.context=context; }
 public Context getContext() { return context; }
 public ViewParent getParent() { return parent; }
 public void setParent(ViewParent parent) { this.parent=parent; }
 public View getRootView() { return parent instanceof View?((View)parent).getRootView():this; }
 public IBinder getWindowToken() {
  if(tokenOverride!=null) return tokenOverride;
  return parent instanceof View?((View)parent).getWindowToken():token;
 }
 public boolean isAttachedToWindow() {
  return attached && (!(parent instanceof View) || ((View)parent).isAttachedToWindow());
 }
 public boolean isShown() {
  return shown && windowVisibility==VISIBLE && (!(parent instanceof View) || ((View)parent).isShown());
 }
 public int getWindowVisibility() { return windowVisibility; }
 public boolean isEnabled() { return enabled; }
 public boolean isFocusable() { return focusable; }
 public int getWidth() { return width; }
 public int getHeight() { return height; }
 public boolean getGlobalVisibleRect(Rect rect) { return globallyVisible && isShown() && width>0 && height>0; }
 public boolean onCheckIsTextEditor() { return false; }
 public boolean hasWindowFocus() { return windowFocused && getRootView().windowFocused; }
 public boolean hasFocus() { return focused; }
 public boolean requestFocus() {
  requestFocusCalls++;
  if(acceptFocus) { getRootView().clearDescendantFocus(); focused=true; }
  if(onRequestFocus!=null) onRequestFocus.run();
  return focused;
 }
 public boolean performClick() { clickCalls++; return true; }
 public void clearDescendantFocus() { focused=false; }
 public WindowInsets getRootWindowInsets() { return getRootView().insets; }
}
''',
    'android/view/ViewGroup.java': '''package android.view;
import android.content.Context; import java.util.ArrayList;
public class ViewGroup extends View {
 private final ArrayList<View> children=new ArrayList<>();
 public ViewGroup(Context context) { super(context); }
 public void addView(View view) { children.add(view); view.setParent(this); }
 public void removeView(View view) { children.remove(view); view.setParent(null); }
 public int getChildCount() { return children.size(); }
 public View getChildAt(int index) { return children.get(index); }
 @Override public void clearDescendantFocus() {
  super.clearDescendantFocus(); for(View child:children) child.clearDescendantFocus();
 }
}
''',
    'android/widget/TextView.java': '''package android.widget;
import android.content.Context; import android.view.View;
public class TextView extends View {
 private CharSequence text="";
 public boolean textEditor; public int selectionStart=-1, selectionEnd=-1;
 public int setTextCalls, selectionCalls, clearComposingCalls;
 public TextView(Context context) { super(context); }
 public CharSequence getText() { return text; }
 public void setText(CharSequence value) { setTextCalls++; text=value; }
 public void setSelection(int start,int end) { selectionCalls++; selectionStart=start; selectionEnd=end; }
 public void clearComposingText() { clearComposingCalls++; }
 @Override public boolean onCheckIsTextEditor() { return textEditor; }
}
''',
    'android/view/inputmethod/InputMethodManager.java': '''package android.view.inputmethod;
import android.view.View;
public class InputMethodManager {
 public static final int SHOW_IMPLICIT=1;
 public boolean served=true, showResult=true;
 public int activeChecks, showCalls, lastFlags; public View lastInput;
 public Runnable onIsActive;
 public boolean isActive(View input) {
  activeChecks++; if(onIsActive!=null) onIsActive.run(); return served && input.hasFocus();
 }
 public boolean showSoftInput(View input,int flags) {
  showCalls++; lastInput=input; lastFlags=flags; return showResult;
 }
}
''',
    'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils;
import java.lang.reflect.Method; import java.util.ArrayList;
public final class KavaReflector {
 public static final ArrayList<String> calls=new ArrayList<>();
 public static Object invokeMethod(Object receiver,String name,Object... args) {
  calls.add(name);
  try {
   for(Method method:receiver.getClass().getMethods()) {
    if(method.getName().equals(name) && method.getParameterCount()==args.length)
     return method.invoke(receiver,args);
   }
  } catch(ReflectiveOperationException ignored) {}
  return null;
 }
}
''',
    'dev/yoo/hooks/items/script/ScriptSendButtonHook.java': '''package dev.yoo.hooks.items.script;
public final class ScriptSendButtonHook {
 public static int calls;
 public static Object findInputView(Object footer) {
  calls++;
  try { return footer.getClass().getField("sharedInput").get(footer); }
  catch(ReflectiveOperationException ignored) { return null; }
 }
}
''',
}


def verify_feature_glue():
    feature = (ROOT / 'app/src/main/java/dev/yoo/feature/gesture/SwipeQuoteFeature.kt').read_text(encoding='utf-8')
    required = (
        'SwipeQuoteInputFocus.findFooter(row, lastFooterRef.get() as? View, ::isChatFooter)',
        'focusChatInput(footer, row, talker)',
        'inputFocus.request(footer, row, talker)',
        'inputFocus::onFooterDetached',
        'inputFocus.close()',
        '{ workScope.isActive() && isQuoteEnabled() }',
    )
    for text in required:
        if text not in feature:
            raise SystemExit(f'Missing production focus integration: {text}')
    quote = feature.split('private fun showNativeQuote(', 1)[1].split('private fun repeatNativeMessage(', 1)[0]
    if quote.index('inputFocus.cancel()') > quote.index('invokeNewQuoteMethod('):
        raise SystemExit('A new quote must invalidate the previous focus request before native work')
    footer_lookup = feature.split('private fun findChatFooterForQuote(', 1)[1].split('private fun locateAdapterBindMethod(', 1)[0]
    if 'currentActivity' in footer_lookup or 'decorView' in footer_lookup:
        raise SystemExit('Footer lookup must not fall back to a different Activity/window')
    if 'requestKeyboardLater(' in feature or 'findNativeQuoteInput(' in feature:
        raise SystemExit('The replaced focus retry path must not remain installed')


def main():
    verify_feature_glue()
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
    sources = [PRODUCTION] + sorted(FIXTURES.glob('*.kt'))
    if len(sources) < 2 or any(not source.is_file() for source in sources):
        raise SystemExit('Missing production helper or swipe_quote_focus contract source')
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    print('Compiling real SwipeQuoteInputFocus with explicit Android/reflection/IME boundary stubs.', flush=True)
    print('This is not an APK build, ART/WeChat/device-IME test or real keyboard validation.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-swipe-quote-focus-') as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        java_sources = []
        for name, text in STUBS.items():
            source = temp / name
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text(text + '\n', encoding='utf-8')
            java_sources.append(source)
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-classpath', cp,
                               '-d', str(classes)] + list(map(str, java_sources)), check=True)
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                               '-jvm-target', '17', '-module-name', 'swipe_quote_focus_contract',
                               '-classpath', cp, '-d', str(classes)] + list(map(str, sources)), check=True)
        subprocess.run(java + ['-cp', cp, 'dev.yoo.feature.gesture.SwipeQuoteInputFocusContract'], check=True)


if __name__ == '__main__':
    main()
