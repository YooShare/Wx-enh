#!/usr/bin/env python3
"""Real production Rust/JNI primitive-array and explicit import regressions.
Synthetic source only: never loads an installed plugin, Android or WeChat.
"""
from pathlib import Path
import argparse, hashlib, os, shlex, subprocess, tempfile
from run_plugin_config_persistence_tests import PRODUCTION, ANDROID_CLASS_DEFINER
ROOT=Path(__file__).resolve().parents[1]
JAVA=r'''
import java.io.*;
import java.nio.file.*;
import me.yun.bsh.rust.BshEngine;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
public final class PrimitiveImportSuite {
 static int checks;
 static void eq(Object expected,Object actual,String label){checks++;if(!java.util.Objects.equals(expected,actual))throw new AssertionError(label+": expected="+expected+", actual="+actual);}
 public static String describe(Object array){return array.getClass().getName()+":"+java.lang.reflect.Array.getLength(array);}
 public static String choose(boolean[] values){return "boolean-array:"+values[1];}
 public static String choose(Object values){return "wrong-object";}
 public static long total(long[] values){long result=0;for(long n:values)result+=n;return result;}
 public static String echo(String[] values){return values[0];}
 static void primitiveArrays() {
  try(RustScriptInterpreter i=new RustScriptInterpreter()){
   i.addClassLoader(PrimitiveImportSuite.class.getClassLoader());
   String[] names={"boolean","byte","char","short","int","long","float","double"};
   String[] desc={"[Z","[B","[C","[S","[I","[J","[F","[D"};
   for(int k=0;k<names.length;k++)for(int length:new int[]{0,1,3})
    eq(desc[k]+":"+length,i.eval("PrimitiveImportSuite.describe(new "+names[k]+"["+length+"]);"),names[k]+" array "+length);
   eq("boolean-array:true",i.eval("boolean[] enabled=new boolean[2]; enabled[1]=true; PrimitiveImportSuite.choose(enabled);"),"boolean exact overload and initialized values");
   eq(6000000001L,i.eval("long[] numbers=new long[2];numbers[0]=3000000000L;numbers[1]=3000000001L;PrimitiveImportSuite.total(numbers);"),"wide primitive contents");
   eq("配置😀",i.eval("String[] labels=new String[1];labels[0]=\"配置😀\";PrimitiveImportSuite.echo(labels);"),"reference arrays unchanged");
  }
 }
 static void explicitImports() {
  try(BshEngine i=new BshEngine()){
   i.evalValue("import java.util.Date;");eq("java.util.Date",i.evalValue("Date.class.getName();"),"initial source import");
   i.evalValue("import java.sql.Date;");eq("java.sql.Date",i.evalValue("Date.class.getName();"),"later source import");
   eq("java.sql.Date",i.evalValue("new Date(0L).getClass().getName();"),"constructor observes latest alias");
   eq("java.util.Date",i.evalValue("java.util.Date.class.getName();"),"fully qualified first class unchanged");
   eq("java.sql.Date",i.evalValue("Date.class.getName();"),"FQN lookup cannot steal explicit alias");
   i.importClass("java.util.Date");eq("java.util.Date",i.evalValue("Date.class.getName();"),"host importClass updates alias");
   i.importClass("java.sql.Date");eq("java.sql.Date",i.evalValue("Date.class.getName();"),"host importClass can replace repeatedly");
   i.evalValue("import java.util.*;");eq("java.sql.Date",i.evalValue("Date.class.getName();"),"wildcard cannot replace explicit import");
  }
  try(BshEngine i=new BshEngine()){
   i.setVariable("Date","ordinary-value");i.importClass("java.util.Date");eq("ordinary-value",i.getVariable("Date"),"import leaves variable binding intact");
  }
 }
 static void jsonImports() {
  try(RustScriptInterpreter i=new RustScriptInterpreter()){
   i.eval("import org.json.JSONObject; import com.alibaba.fastjson2.JSONObject;");
   eq("com.alibaba.fastjson2.JSONObject",i.eval("JSONObject.class.getName();"),"original JSON import order");
   eq(1,i.eval("JSONObject.parseObject(\"{\\\"n\\\":1}\").getInteger(\"n\");"),"Fastjson static parse and Integer conversion");
   eq("org.json.JSONObject",i.eval("new org.json.JSONObject().getClass().getName();"),"org JSON FQN remains independent");
   eq("com.alibaba.fastjson2.JSONObject",i.eval("JSONObject.class.getName();"),"FQN resolution leaves JSON import intact");
   i.eval("import org.json.JSONObject;");eq("org.json.JSONObject",i.eval("JSONObject.class.getName();"),"reverse explicit JSON import");
   eq(7,i.eval("new JSONObject(\"{\\\"n\\\":7}\").getInt(\"n\");"),"org JSON parser still works");
   eq("com.alibaba.fastjson2.JSONObject",i.eval("com.alibaba.fastjson2.JSONObject.class.getName();"),"Fastjson FQN remains independent");
   eq("org.json.JSONObject",i.eval("JSONObject.class.getName();"),"FQN cannot replace reverse alias");
  }
 }
 public static void main(String[] args){BshEngine.setLibraryLoader(()->System.load(args[0]));primitiveArrays();explicitImports();jsonImports();if(checks<40)throw new AssertionError("Missing checks");System.out.println("PASS primitive/import contracts: assertions="+checks+"; real JNI; no Android/user plugin/network");}
}
'''
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--native-library',required=True);p.add_argument('--json-jar');p.add_argument('--fastjson-jar');a=p.parse_args()
    lib=Path(a.native_library).resolve(strict=True)
    jars=[Path(a.json_jar) if a.json_jar else ROOT.parent/'toolchain/json-20240303.jar']
    fast=Path(a.fastjson_jar) if a.fastjson_jar else next(Path('/root/.gradle/caches/modules-2/files-2.1/com.alibaba.fastjson2/fastjson2').glob('2.0.61.android8/*/*.jar'))
    jars.append(fast)
    for jar in jars:assert jar.is_file(),jar
    sources=[ROOT/name for name in PRODUCTION]+sorted((ROOT/'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess').glob('*.java'))+[ANDROID_CLASS_DEFINER]
    hashes={str(s.relative_to(ROOT)):hashlib.sha256(s.read_bytes()).hexdigest() for s in sources}
    with tempfile.TemporaryDirectory(prefix='primitive-import-contract-') as d:
        d=Path(d);classes=d/'classes';classes.mkdir();host=d/'PrimitiveImportSuite.java';host.write_text(JAVA,encoding='utf-8')
        cp=os.pathsep.join(map(str,[classes,*jars]))
        subprocess.run(shlex.split(os.environ.get('JAVAC','javac'))+['--release','17','-encoding','UTF-8','-proc:none','-cp',cp,'-d',str(classes),*map(str,sources),str(host)],check=True)
        subprocess.run(shlex.split(os.environ.get('JAVA','java'))+['-Xcheck:jni','-Xmx384m','-cp',cp,'PrimitiveImportSuite',str(lib)],check=True,timeout=90)
    assert all(hashlib.sha256((ROOT/n).read_bytes()).hexdigest()==h for n,h in hashes.items())
    print('native_sha256='+hashlib.sha256(lib.read_bytes()).hexdigest())
if __name__=='__main__':main()
