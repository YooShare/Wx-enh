#!/usr/bin/env python3
"""Fresh production bridge/Rust JNI tests with Android-shaped Adapter host fixtures.

No actual Android widget, user plugin, WeChat process or database runs. --native-library
must identify the host Linux JNI library, never the Android artifact.
"""
from pathlib import Path
import argparse,hashlib,os,shlex,subprocess,tempfile
from run_notice_fix_tests import local_test_jar
ROOT=Path(__file__).resolve().parents[1]
PRODUCTION=[
 'app/src/main/java/bshrs/Bridge.java','app/src/main/java/bshrs/Native.java',
 'app/src/main/java/bshrs/PluginCompatibility.java',
 'app/src/main/java/bshrs/PluginDataPathCompat.java',
 'app/src/main/java/me/yun/bsh/rust/BshEngine.java','app/src/main/java/me/yun/bsh/rust/Native.java',
 'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptInterpreter.java',
 'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java',
 'app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSyntaxValidator.java',
]
EXPECTED=12

def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--native-library',required=True);a=p.parse_args()
 lib=Path(a.native_library).resolve(strict=True)
 jars=[local_test_jar(None,'JUNIT_JAR','junit','junit','4.13.2'),local_test_jar(None,'HAMCREST_JAR','org.hamcrest','hamcrest-core','1.3')]
 sources=[ROOT/n for n in PRODUCTION]+sorted((ROOT/'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess').glob('*.java'))+[ROOT/'scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java']+sorted((ROOT/'scripts/tests/plugin_adapter_compat').rglob('*.java'))
 hashes={str(s.relative_to(ROOT)):hashlib.sha256(s.read_bytes()).hexdigest() for s in sources}
 print('Real production Bridge + Rust JNI; synthetic Adapter/ListAdapter/SpinnerAdapter and host attach dispatch; ART/widget/WeChat=not executed',flush=True)
 with tempfile.TemporaryDirectory(prefix='plugin-adapter-compat-') as temp:
  classes=Path(temp)/'classes';classes.mkdir();suite=Path(temp)/'AdapterSuite.java'
  suite.write_text('''import org.junit.runner.*;import me.yun.bsh.rust.BshEngine;
public class AdapterSuite {public static void main(String[] args) throws Exception {
 BshEngine.setLibraryLoader(()->System.load(args[0]));
 Class<?> c=Class.forName("pluginadapter.AdapterCompatibilityTest");int declared=0;
 for(java.lang.reflect.Method m:c.getMethods())if(m.isAnnotationPresent(org.junit.Test.class))declared++;
 Result r=JUnitCore.runClasses(c);for(org.junit.runner.notification.Failure f:r.getFailures())System.err.println(f.getTrace());
 int expected=Integer.parseInt(args[1]);
 if(declared!=expected||r.getRunCount()!=expected||!r.wasSuccessful()||r.getIgnoreCount()!=0||r.getAssumptionFailureCount()!=0)
 throw new AssertionError("Adapter tests failed: declared="+declared+", ran="+r.getRunCount()+", failed="+r.getFailureCount());
 System.out.println("Plugin Adapter compatibility PASS: discovered="+declared+"; ran="+r.getRunCount()+"; ignored=0; assumptions=0");}}
''')
  cp=os.pathsep.join(map(str,[classes]+jars))
  subprocess.run(shlex.split(os.environ.get('JAVAC','javac'))+['--release','17','-encoding','UTF-8','-cp',cp,'-d',str(classes)]+list(map(str,sources+[suite])),check=True)
  subprocess.run(shlex.split(os.environ.get('JAVA','java'))+['-Xcheck:jni','-Xmx512m','-cp',cp,'AdapterSuite',str(lib),str(EXPECTED)],check=True)
 assert all(hashlib.sha256((ROOT/n).read_bytes()).hexdigest()==h for n,h in hashes.items()),'Source changed during tests'
 for n,h in hashes.items():print('source_sha256='+h+' '+n)
 print('native_sha256='+hashlib.sha256(lib.read_bytes()).hexdigest())
if __name__=='__main__':main()
