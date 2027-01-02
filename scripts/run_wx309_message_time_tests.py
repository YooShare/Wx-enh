#!/usr/bin/env python3
"""Execute real message-bottom layout/click/state helpers with explicit Android View boundaries.

No Gradle, APK building, APK class execution, network, WeChat or user data. With
--project-abi, also runs the prior production regressions and complete feature
compilation against the real bundled Android/DexKit APIs and existing dependency
classes. Synthetic Views model layout params, first-pass wrap-content row measurement and
observer delivery, not Android ART, RecyclerView scrolling or IME.
"""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile
import sys

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
PROD = ROOT / 'app/src/main/java/dev/yoo/hooks/items/yooextra'
FIX = ROOT / 'scripts/tests/wx309_message_time'
TOOLS = ROOT.parent / '.dev-tools'

MODEL = {
'android/content/Context.java': 'package android.content;public class Context {}',
'android/graphics/Rect.java': '''package android.graphics;public class Rect {
  public int left,top,right,bottom;public Rect(){this(0,0,0,0);}public Rect(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
  public int width(){return right-left;} public int height(){return bottom-top;}
  public void offset(int x,int y){left+=x;right+=x;top+=y;bottom+=y;}public void set(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}}
''',
'android/view/ViewParent.java': 'package android.view;public interface ViewParent {}',
'android/view/Gravity.java': 'package android.view;public class Gravity {public static final int LEFT=3,RIGHT=5;}',
 'android/os/Build.java': '''package android.os;public final class Build {public static final class VERSION {public static int SDK_INT=35;}}
 ''',
 'android/view/WindowInsets.java': '''package android.view;public class WindowInsets {boolean ime;public WindowInsets(boolean value){ime=value;}public boolean isVisible(int type){return type==Type.ime()&&ime;}public static final class Type {public static int ime(){return 8;}}}
 ''',
 'android/view/ViewTreeObserver.java': '''package android.view;import java.util.*;
 public class ViewTreeObserver {public interface OnPreDrawListener{boolean onPreDraw();}
  public interface OnGlobalLayoutListener{void onGlobalLayout();}public interface OnScrollChangedListener{void onScrollChanged();}
  private final Set<OnPreDrawListener> listeners=new LinkedHashSet<>();
  private final Set<OnGlobalLayoutListener> globals=new LinkedHashSet<>();private final Set<OnScrollChangedListener> scrolls=new LinkedHashSet<>();
  public boolean isAlive(){return true;} public void addOnPreDrawListener(OnPreDrawListener l){listeners.add(l);}
  public void removeOnPreDrawListener(OnPreDrawListener l){listeners.remove(l);}
  public List<OnPreDrawListener> snapshot(){return new ArrayList<>(listeners);}
  public void dispatch(){dispatch(snapshot());}public void dispatch(List<OnPreDrawListener> copy){for(var l:copy)l.onPreDraw();}
  public void addOnGlobalLayoutListener(OnGlobalLayoutListener l){globals.add(l);}public void removeOnGlobalLayoutListener(OnGlobalLayoutListener l){globals.remove(l);}
  public void addOnScrollChangedListener(OnScrollChangedListener l){scrolls.add(l);}public void removeOnScrollChangedListener(OnScrollChangedListener l){scrolls.remove(l);}
  public void dispatchGlobal(){for(var l:new ArrayList<>(globals))l.onGlobalLayout();}public void dispatchScroll(){for(var l:new ArrayList<>(scrolls))l.onScrollChanged();}
  public int globalCount(){return globals.size();}public int scrollCount(){return scrolls.size();}
  public int count(){return listeners.size();}}
 ''',
'android/view/View.java': '''package android.view;import android.content.Context;import java.util.*;
public class View implements ViewParent {
 public static final int NO_ID=-1,VISIBLE=0,INVISIBLE=4,GONE=8,LAYOUT_DIRECTION_LTR=0,LAYOUT_DIRECTION_RTL=1,TEXT_ALIGNMENT_GRAVITY=1;
 public interface OnClickListener{void onClick(View v);}public interface OnLongClickListener{boolean onLongClick(View v);}
 public interface OnLayoutChangeListener{void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob);}
 public interface OnAttachStateChangeListener{void onViewAttachedToWindow(View v);void onViewDetachedFromWindow(View v);}
 final Context context;ViewParent parent;ViewGroup.LayoutParams params=new ViewGroup.LayoutParams(-2,-2);
  int id=-1,visibility,layoutDirection,textAlignment,left,top,right,bottom,pl,pt,pr,pb,measuredWidth,measuredHeight,scrollY,scrollRange;
  android.view.WindowInsets rootInsets;android.graphics.Rect visibleFrame;
 boolean attached=true,clickable,longClickable;Object tag;float tx,ty;static int nextId=100;
 OnClickListener click;OnLongClickListener longClick;final Set<OnLayoutChangeListener> layouts=new LinkedHashSet<>();
 final Set<OnAttachStateChangeListener> attaches=new LinkedHashSet<>();final ViewTreeObserver observer=new ViewTreeObserver();
 public int layoutParamWrites;public View(Context c){context=c;}
 public Context getContext(){return context;}public ViewParent getParent(){return parent;}public void setParent(ViewParent p){parent=p;}
 public int getId(){return id;}public void setId(int i){id=i;}public static int generateViewId(){return nextId++;}
 public Object getTag(){return tag;}public void setTag(Object t){tag=t;}
 public int getVisibility(){return visibility;}public void setVisibility(int v){visibility=v;}
 public boolean isAttachedToWindow(){return attached&&(!(parent instanceof View)||((View)parent).isAttachedToWindow());}
 public boolean isShown(){return visibility==VISIBLE&&(!(parent instanceof View)||((View)parent).isShown());}
 public int getLayoutDirection(){return layoutDirection;}public void setLayoutDirection(int d){layoutDirection=d;}
 public int getTextAlignment(){return textAlignment;}public void setTextAlignment(int a){textAlignment=a;}
 public ViewGroup.LayoutParams getLayoutParams(){return params;}public void setLayoutParams(ViewGroup.LayoutParams p){params=p;layoutParamWrites++;}
  public int getWidth(){return right-left;}public int getHeight(){return bottom-top;}public View getRootView(){View v=this;while(v.parent instanceof View)v=(View)v.parent;return v;}
  public android.view.WindowInsets getRootWindowInsets(){return getRootView().rootInsets;}public void setRootWindowInsets(android.view.WindowInsets i){rootInsets=i;}
  public void requestApplyInsets(){}
  public void getWindowVisibleDisplayFrame(android.graphics.Rect out){if(visibleFrame==null){out.set(0,0,getRootView().getWidth(),getRootView().getHeight());}else{out.set(visibleFrame.left,visibleFrame.top,visibleFrame.right,visibleFrame.bottom);}}
  public void setWindowVisibleDisplayFrame(android.graphics.Rect r){visibleFrame=r;}
  public boolean canScrollVertically(int direction){return direction>0?scrollY<scrollRange:direction<0&&scrollY>0;}
  public void scrollBy(int x,int y){scrollY=Math.max(0,Math.min(scrollRange,scrollY+y));observer.dispatchScroll();}
  public void setScrollRange(int value){scrollRange=Math.max(0,value);}public void setScrollYForTest(int value){scrollY=Math.max(0,Math.min(scrollRange,value));}public int getScrollY(){return scrollY;}
  public boolean post(Runnable r){r.run();return true;}public boolean postDelayed(Runnable r,long delay){r.run();return true;}
 public int getLeft(){return left;}public int getTop(){return top;}public int getRight(){return right;}public int getBottom(){return bottom;}
 public void layout(int l,int t,int r,int b){int ol=left,ot=top,or=right,ob=bottom;left=l;top=t;right=r;bottom=b;
  if(l!=ol||t!=ot||r!=or||b!=ob)for(var listener:new ArrayList<>(layouts))listener.onLayoutChange(this,l,t,r,b,ol,ot,or,ob);}
 public int getPaddingLeft(){return pl;}public int getPaddingTop(){return pt;}public int getPaddingRight(){return pr;}public int getPaddingBottom(){return pb;}
 public void setPadding(int l,int t,int r,int b){pl=l;pt=t;pr=r;pb=b;}
 public float getTranslationX(){return tx;}public void setTranslationX(float v){tx=v;}
 public float getTranslationY(){return ty;}public void setTranslationY(float v){ty=v;}
 public void measure(int w,int h){measuredWidth=params.width>=0?params.width:getWidth();measuredHeight=params.height>=0?params.height:getHeight();}
 public int getMeasuredWidth(){return measuredWidth;}public int getMeasuredHeight(){return measuredHeight;}
 public void addOnLayoutChangeListener(OnLayoutChangeListener l){layouts.add(l);}public void removeOnLayoutChangeListener(OnLayoutChangeListener l){layouts.remove(l);}
 public int layoutListenerCount(){return layouts.size();}public List<OnLayoutChangeListener> layoutSnapshot(){return new ArrayList<>(layouts);}
 public void addOnAttachStateChangeListener(OnAttachStateChangeListener l){attaches.add(l);}public void removeOnAttachStateChangeListener(OnAttachStateChangeListener l){attaches.remove(l);}
 public ViewTreeObserver getViewTreeObserver(){return observer;}
 public void detach(){attached=false;for(var l:new ArrayList<>(attaches))l.onViewDetachedFromWindow(this);}
 public void attach(){attached=true;for(var l:new ArrayList<>(attaches))l.onViewAttachedToWindow(this);}
 public void setOnClickListener(OnClickListener l){click=l;clickable=l!=null;}public OnClickListener clickSnapshot(){return click;}
 public boolean performClick(){if(click!=null){click.onClick(this);return true;}return false;}
 public boolean isClickable(){return clickable;}public void setClickable(boolean b){clickable=b;}
 public void setOnLongClickListener(OnLongClickListener l){longClick=l;longClickable=l!=null;}
 public boolean performLongClick(){return longClick!=null&&longClick.onLongClick(this);}
 public boolean isLongClickable(){return longClickable;}public void setLongClickable(boolean b){longClickable=b;}
 protected void setMeasuredDimension(int w,int h){measuredWidth=w;measuredHeight=h;}
 public static int resolveSize(int desired,int spec){int mode=MeasureSpec.getMode(spec),size=MeasureSpec.getSize(spec);return mode==MeasureSpec.EXACTLY?size:mode==MeasureSpec.AT_MOST?Math.min(desired,size):desired;}
 public static class MeasureSpec {public static final int UNSPECIFIED=0,EXACTLY=0x40000000,AT_MOST=0x80000000;
  public static int makeMeasureSpec(int size,int mode){return(size&0x3fffffff)|mode;}public static int getSize(int s){return s&0x3fffffff;}public static int getMode(int s){return s&0xc0000000;}}
}
''',
 'android/view/ViewGroup.java': '''package android.view;import android.content.Context;import android.graphics.Rect;import java.util.*;
public class ViewGroup extends View {
 final List<View> children=new ArrayList<>();public ViewGroup(Context c){super(c);}
 public void addView(View v){addView(v,children.size(),v.getLayoutParams());}
 public void addView(View v,LayoutParams p){addView(v,children.size(),p);}
 public void addView(View v,int i,LayoutParams p){if(v.getParent()!=null)throw new AssertionError("reparented host view");children.add(i,v);v.setParent(this);v.setLayoutParams(p);}
 public void removeView(View v){if(children.remove(v))v.setParent(null);}
 public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}public int indexOfChild(View v){return children.indexOf(v);}
 public void performLayout(){for(View child:new ArrayList<>(children))if(child instanceof ViewGroup)((ViewGroup)child).performLayout();}
 public void offsetDescendantRectToMyCoords(View v,Rect r){View current=v;while(current!=this){r.offset(current.getLeft(),current.getTop());
  if(!(current.getParent() instanceof View))throw new AssertionError("outside root");current=(View)current.getParent();}}
 public static class LayoutParams {public static final int WRAP_CONTENT=-2,MATCH_PARENT=-1;public int width,height;public LayoutParams(int w,int h){width=w;height=h;}}
 public static class MarginLayoutParams extends LayoutParams {public int leftMargin,topMargin,rightMargin,bottomMargin;
  public MarginLayoutParams(int w,int h){super(w,h);}}
}
 ''',
 'androidx/recyclerview/widget/RecyclerView.java': '''package androidx.recyclerview.widget;import android.content.Context;import android.view.ViewGroup;
 public class RecyclerView extends ViewGroup {public RecyclerView(Context c){super(c);}}
 ''',
'android/widget/TextView.java': '''package android.widget;import android.view.View;import android.content.Context;
public class TextView extends View {int maxWidth=Integer.MAX_VALUE,gravity;public int intrinsicWidth=80,intrinsicHeight=18;
 public TextView(Context c){super(c);}public int getMaxWidth(){return maxWidth;}public void setMaxWidth(int w){maxWidth=w;}
 public int getGravity(){return gravity;}public void setGravity(int g){gravity=g;}
 @Override public void measure(int w,int h){super.measure(w,h);measuredW=Math.min(intrinsicWidth+getPaddingLeft()+getPaddingRight(),Math.min(maxWidth,MeasureSpec.getSize(w)));measuredH=intrinsicHeight+getPaddingTop()+getPaddingBottom();}
 int measuredW,measuredH;@Override public int getMeasuredWidth(){return measuredW;}@Override public int getMeasuredHeight(){return measuredH;}}
''',
'android/widget/RelativeLayout.java': '''package android.widget;import android.view.ViewGroup;import android.content.Context;
public class RelativeLayout extends ViewGroup {public static final int BELOW=3,ALIGN_PARENT_LEFT=9,ALIGN_PARENT_RIGHT=11;
 public RelativeLayout(Context c){super(c);}
 // Fixture-only wrap-content measure: INVISIBLE participates, GONE does not.
 // Resolve BELOW dependencies before layout/pre-draw; no real RecyclerView is simulated.
 @Override public void measure(int w,int h){int bottom=getPaddingTop();
  for(int i=0;i<getChildCount();i++){android.view.View v=getChildAt(i);if(v.getVisibility()!=GONE)v.measure(w,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));}
  for(int i=0;i<getChildCount();i++){android.view.View v=getChildAt(i);if(v.getVisibility()!=GONE){int margin=v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams?((ViewGroup.MarginLayoutParams)v.getLayoutParams()).bottomMargin:0;bottom=Math.max(bottom,measuredBottom(v,new java.util.HashSet<>())+margin);}}
  int desired=getLayoutParams().height>=0?getLayoutParams().height:bottom+getPaddingBottom();
  setMeasuredDimension(resolveSize(getWidth(),w),resolveSize(desired,h));}
 private int measuredBottom(android.view.View v,java.util.Set<android.view.View> seen){if(!seen.add(v))throw new AssertionError("cyclic BELOW");
  int top=Math.max(getPaddingTop(),v.getTop());
  if(v.getLayoutParams() instanceof LayoutParams){LayoutParams p=(LayoutParams)v.getLayoutParams();top=getPaddingTop()+p.topMargin;
   if(p.rules[BELOW]!=0){for(int j=0;j<getChildCount();j++){android.view.View a=getChildAt(j);if(a.getId()==p.rules[BELOW]&&a.getVisibility()!=GONE){top=measuredBottom(a,seen)+p.topMargin;break;}}}}
  return top+v.getMeasuredHeight();}
 @Override public void performLayout(){super.performLayout();for(int i=0;i<getChildCount();i++){
  android.view.View v=getChildAt(i);if(!(v instanceof TextView)||!(v.getLayoutParams() instanceof LayoutParams))continue;
  LayoutParams p=(LayoutParams)v.getLayoutParams();if(p.rules[BELOW]==0)continue;
  android.view.View anchor=null;for(int j=0;j<getChildCount();j++)if(getChildAt(j).getId()==p.rules[BELOW])anchor=getChildAt(j);
  if(anchor==null)continue;int x=p.rules[ALIGN_PARENT_RIGHT]!=0?getWidth()-getPaddingRight()-p.rightMargin-v.getMeasuredWidth():getPaddingLeft()+p.leftMargin;
  int y=anchor.getBottom()+p.topMargin;v.layout(x,y,x+v.getMeasuredWidth(),y+v.getMeasuredHeight());}}
 public static class LayoutParams extends ViewGroup.MarginLayoutParams {
 final int[] rules=new int[22];public LayoutParams(int w,int h){super(w,h);}public void addRule(int rule,int id){rules[rule]=id;}
 public void addRule(int rule){rules[rule]=-1;}public int[] getRules(){return rules;}}}
''',
'android/widget/LinearLayout.java': '''package android.widget;import android.view.ViewGroup;import android.content.Context;
public class LinearLayout extends ViewGroup {public static final int HORIZONTAL=0,VERTICAL=1;int orientation=VERTICAL;
 public LinearLayout(Context c){super(c);}public int getOrientation(){return orientation;}public void setOrientation(int o){orientation=o;}
 @Override public void measure(int w,int h){if(orientation!=VERTICAL){super.measure(w,h);return;}int total=getPaddingTop()+getPaddingBottom();
  for(int i=0;i<getChildCount();i++){android.view.View v=getChildAt(i);if(v.getVisibility()==GONE)continue;v.measure(w,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
   int margins=0;if(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){var p=(ViewGroup.MarginLayoutParams)v.getLayoutParams();margins=p.topMargin+p.bottomMargin;}total+=v.getMeasuredHeight()+margins;}
  setMeasuredDimension(resolveSize(getWidth(),w),resolveSize(getLayoutParams().height>=0?getLayoutParams().height:total,h));}
 @Override public void performLayout(){super.performLayout();if(orientation!=VERTICAL)return;int bottom=getPaddingTop();for(int i=0;i<getChildCount();i++){
  android.view.View v=getChildAt(i);if(v instanceof TextView&&v.getLayoutParams() instanceof LayoutParams){LayoutParams p=(LayoutParams)v.getLayoutParams();
   int x=p.gravity==android.view.Gravity.RIGHT?getWidth()-getPaddingRight()-p.rightMargin-v.getMeasuredWidth():getPaddingLeft()+p.leftMargin;
   int y=bottom+p.topMargin;v.layout(x,y,x+v.getMeasuredWidth(),y+v.getMeasuredHeight());bottom=v.getBottom()+p.bottomMargin;
  }else bottom=Math.max(bottom,v.getBottom());}}
 public static class LayoutParams extends ViewGroup.MarginLayoutParams {public int gravity;public LayoutParams(int w,int h){super(w,h);}}}
''',
}


def run(command):
    subprocess.run(list(map(str, command)), check=True, timeout=180)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project-abi', action='store_true')
    parser.add_argument('--probe-bottom', action='store_true',
                        help='Also report first vs. final heights for two multi-branch RelativeLayout fixtures.')
    options = parser.parse_args()
    java_home = Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    suffix = '.exe' if os.name == 'nt' else ''
    java, javac = java_home / ('bin/java' + suffix), java_home / ('bin/javac' + suffix)
    dists = Path(os.environ.get('GRADLE_USER_HOME', TOOLS / 'gradle-user-home')) / 'wrapper/dists'
    compiler_candidates = list(dists.glob('**/lib/kotlin-compiler-embeddable-*.jar'))
    if not compiler_candidates:
        raise SystemExit('Missing offline Kotlin compiler; no download attempted')
    lib = compiler_candidates[-1].parent
    compiler = list(lib.glob('kotlin*.jar')) + list(lib.glob('annotations*.jar')) + list(lib.glob('trove4j*.jar'))
    runtime = list(lib.glob('kotlin-stdlib-*.jar')) + list(lib.glob('annotations*.jar'))
    research = ROOT / 'build/wx309-message-time-tests'; research.mkdir(parents=True, exist_ok=True)
    output = Path(tempfile.mkdtemp(prefix='message-time-tests-', dir=research))
    classes = output / 'classes'; classes.mkdir()
    java_sources = []
    for name, text in MODEL.items():
        path = output / 'sources' / name; path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding='utf8', newline='\n'); java_sources.append(path)
    cp = os.pathsep.join(map(str, [classes] + runtime))
    run([javac, '-encoding', 'UTF-8', '--release', '17', '-cp', cp, '-d', classes] + java_sources)
    source = [PROD / name for name in ('MessageDetailsState.kt', 'MessageDetailsPreDrawQueue.kt',
                                       'MessageDetailsImeCoordinator.kt', 'MessageDetailsLayout.kt', 'MessageDetailsAnchorSelection.kt',
                                       'MessageDetailsClickBinding.kt', 'MessageDetailsGeometry.kt')]
    source += [ROOT / 'app/src/main/java/dev/yoo/hooks/items/yooextra/RecalledBadgePlacement.kt',
               ROOT / 'scripts/tests/wx308_message_time/RecalledBadgePlacementRegression.kt']
    run([java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
         'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17',
         '-classpath', cp, '-d', classes] + source + [FIX / 'MessageBottomRegression.kt'])
    args = ['--probe-bottom'] if options.probe_bottom else []
    run([java, '-cp', cp, 'dev.yoo.hooks.items.yooextra.MessageBottomRegressionKt'] + args)
    run([java, '-cp', cp, 'dev.yoo.hooks.items.yooextra.RecalledBadgePlacementRegressionKt'])
    print('Artifacts: ' + str(output), flush=True)
    if options.project_abi:
        run([sys.executable, ROOT / 'scripts/run_wx308_message_time_tests.py', '--project-abi'])


if __name__ == '__main__':
    main()
