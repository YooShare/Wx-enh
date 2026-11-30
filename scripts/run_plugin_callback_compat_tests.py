#!/usr/bin/env python3
"""Real Rust/JNI callback liveness, ownership and UI-affinity contracts.

Synthetic Java host gates/Looper only. Never runs an installed plugin, Android UI,
WeChat, real contacts or network. An optional immutable source ZIP reproduces Code14.
"""
from pathlib import Path
import argparse,hashlib,os,shlex,subprocess,tempfile,zipfile
from run_notice_fix_tests import local_test_jar
ROOT=Path(__file__).resolve().parents[1]
PRODUCTION=[
 'app/src/main/java/bshrs/Bridge.java','app/src/main/java/bshrs/Native.java','app/src/main/java/bshrs/PluginCompatibility.java',
 'app/src/main/java/me/yun/bsh/rust/BshEngine.java','app/src/main/java/me/yun/bsh/rust/Native.java',
 'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptInterpreter.java',
 'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java',
 'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSyntaxValidator.java',
]
EXPECTED=10

def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--native-library',required=True);p.add_argument('--baseline-source-zip');a=p.parse_args()
 lib=Path(a.native_library).resolve(strict=True)
 jars=[local_test_jar(None,'JUNIT_JAR','junit','junit','4.13.2'),local_test_jar(None,'HAMCREST_JAR','org.hamcrest','hamcrest-core','1.3')]
 names=PRODUCTION+[str(x.relative_to(ROOT)) for x in sorted((ROOT/'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess').glob('*.java'))]
 boundary=[ROOT/'scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java']+sorted((ROOT/'scripts/tests/plugin_callback_compat').rglob('*.java'))
 print('Real production interpreter/Rust JNI with synthetic delayed UI and blocking host calls; no actual user plugin/widget/contacts.',flush=True)
 with tempfile.TemporaryDirectory(prefix='plugin-callback-compat-') as temp:
  temp=Path(temp);classes=temp/'classes';classes.mkdir()
  if a.baseline_source_zip:
   archive=Path(a.baseline_source_zip).resolve(strict=True)
   assert hashlib.sha256(archive.read_bytes()).hexdigest()=='a2118c0aa35d7ddf115a3bb546faea5695db3461d6be0bd20de87345b7f05948'
   with zipfile.ZipFile(archive) as z:
    sources=[]
    for name in names:
     dest=temp/'baseline'/name;dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(z.read('Yoo-1.4.4-source/'+name));sources.append(dest)
   print('Baseline: delivered Code14 archive; no reads from in-progress production edits.',flush=True)
  else:sources=[ROOT/n for n in names]+[ROOT/'app/src/main/java/bshrs/PluginDataPathCompat.java']
  hashes={str(s):hashlib.sha256(s.read_bytes()).hexdigest() for s in sources+boundary}
  suite=temp/'CallbackSuite.java';suite.write_text('''import org.junit.runner.*;import me.yun.bsh.rust.BshEngine;
public class CallbackSuite {public static void main(String[] args)throws Exception{
 android.os.Looper.installFixtureMainThread();BshEngine.setLibraryLoader(()->System.load(args[0]));
 Class<?> c=Class.forName("callbackcompat.CallbackCompatibilityTest");int discovered=0;
 for(java.lang.reflect.Method m:c.getMethods())if(m.isAnnotationPresent(org.junit.Test.class))discovered++;
 Result r=JUnitCore.runClasses(c);for(org.junit.runner.notification.Failure f:r.getFailures())System.err.println(f.getTrace());
 if(discovered!=10||r.getRunCount()!=10||!r.wasSuccessful()||r.getIgnoreCount()!=0||r.getAssumptionFailureCount()!=0)
 throw new AssertionError("Callback suite failed: discovered="+discovered+", ran="+r.getRunCount()+", failed="+r.getFailureCount());
 System.out.println("Plugin callback compatibility PASS: discovered=10; ran=10; ignored=0; assumptions=0");}}
''')
  cp=os.pathsep.join(map(str,[classes]+jars))
  subprocess.run(shlex.split(os.environ.get('JAVAC','javac'))+['--release','17','-encoding','UTF-8','-cp',cp,'-d',str(classes)]+list(map(str,sources+boundary+[suite])),check=True)
  env=os.environ.copy();env['BSH_RS_CALLBACK_TIMEOUT_MS']='700'
  subprocess.run(shlex.split(os.environ.get('JAVA','java'))+['-Xcheck:jni','-Xmx512m','-cp',cp,'CallbackSuite',str(lib)],env=env,check=True,timeout=45)
  assert all(hashlib.sha256(Path(n).read_bytes()).hexdigest()==h for n,h in hashes.items()),'Source changed during tests'
  for n,h in hashes.items():print('source_sha256='+h+' '+n)
 print('native_sha256='+hashlib.sha256(lib.read_bytes()).hexdigest())
if __name__=='__main__':main()
