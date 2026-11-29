#!/usr/bin/env python3
"""Offline contracts for local-only plugin policy and non-executing source editing.

Compiles the real policy, source-file helper and settings with host/file boundary fixtures.
No interpreter, plugin main.java, WeChat process, Gradle or network runs in this test.
The original runtime/ZIP manager/ART hook behavior is outside this fixture contract.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached, local_test_jar

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / 'app/src/main/java/h/Hchat/hooks/items/script'

JAVA_STUBS = {
    'android/content/Context.java': '''package android.content;
public class Context {
 public final java.io.File root;
 public Context(java.io.File root) { this.root=root; }
}''',
    'android/system/Os.java': '''package android.system;
public class Os {
 public static void rename(String source,String target) throws java.io.IOException {
  java.nio.file.Files.move(java.nio.file.Path.of(source),java.nio.file.Path.of(target),
   java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
 }
}''',
    'wxenh/LocalPluginSuite.java': '''package wxenh;
public class LocalPluginSuite {
 public static void main(String[] args) throws Exception {
  Class<?> test=Class.forName(args[0]);
  java.util.concurrent.atomic.AtomicInteger skipped=new java.util.concurrent.atomic.AtomicInteger();
  org.junit.runner.JUnitCore runner=new org.junit.runner.JUnitCore();
  runner.addListener(new org.junit.runner.notification.RunListener() {
   public void testAssumptionFailure(org.junit.runner.notification.Failure f) { skipped.incrementAndGet(); }
  });
  org.junit.runner.Result result=runner.run(test);
  for(org.junit.runner.notification.Failure failure:result.getFailures()) System.err.println(failure.getTrace());
  if(!result.wasSuccessful() || result.getRunCount()!=8 || result.getIgnoreCount()!=0 || skipped.get()!=0)
   throw new AssertionError("Local-plugin suite failed/skipped: "+result.getRunCount());
  System.out.println("Wx-enh local-plugin contracts PASS: 8 tests; skipped=0; plugin evaluation=absent");
 }
}''',
}
KOTLIN_STUBS = {
    'RuntimeBoundary.kt': '''package h.Hchat.hooks.items.script
import android.content.Context
object ScriptPluginRuntime {
 var enabled=true
 var globalEnabled=true
 var disableCalls=0
 var reloadCalls=0
 var observerRefreshCalls=0
 var disableFailure: Throwable?=null
 fun reset() { enabled=true;globalEnabled=true;disableCalls=0;reloadCalls=0;observerRefreshCalls=0;disableFailure=null }
 fun scriptDir(context: Context)=context.root
 fun setPluginEnabled(context: Context,id:String,next:Boolean):Result<Unit> {
  check(!next) { "Saving source attempted to enable code" }
  disableCalls++
  disableFailure?.let { return Result.failure(it) }
  enabled=false
  return Result.success(Unit)
 }
 fun refreshPluginObserver(context:Context,id:String) { observerRefreshCalls++ }
 fun isPluginEnabled(context:Context,id:String)=enabled
 fun reloadPlugin(context:Context,id:String):Result<Unit> { reloadCalls++;return Result.success(Unit) }
}
internal object ScriptPluginTransactionCoordinator {
 fun <T> withPluginLocks(context:Context,ids:Collection<String>,block:()->T):T=synchronized(this) { block() }
}
''',
    'StorageBoundary.kt': '''package h.Hchat.preferences
import android.content.Context
import h.Hchat.hooks.items.script.ScriptPluginRuntime
object HchatStorage {
 fun preferences(context:Context,name:String)=Prefs()
}
class Prefs {
 fun getBoolean(key:String,default:Boolean)=ScriptPluginRuntime.globalEnabled
}
''',
    'LoggingBoundary.kt': '''package h.Hchat.utils
object HLog {
 @JvmStatic fun e(message:String) {}
 @JvmStatic fun e(message:String,error:Throwable?) {}
}
''',
}


def static_boundary_checks():
    policy = (SCRIPT / 'WxEnhLocalPluginPolicy.kt').read_text()
    for value in ('AGENT_ENABLED = false', 'ONLINE_PLUGINS_ENABLED = false', 'MODULE_UPDATES_ENABLED = false'):
        assert value in policy
    checks = {
        'market/PluginMarketClient.kt': ['WxEnhLocalPluginPolicy.requireOnlinePlugins()', 'WxEnhLocalPluginPolicy.requireModuleUpdates()'],
        'agent/ScriptPluginAgentClient.kt': ['WxEnhLocalPluginPolicy.requireAgent()'],
        'agent/ScriptPluginAgentMcpClient.kt': ['WxEnhLocalPluginPolicy.requireAgent()'],
        'agent/ScriptPluginAgentWebSearch.kt': ['WxEnhLocalPluginPolicy.requireAgent()'],
        'agent/CodexWebGuard.kt': ['WxEnhLocalPluginPolicy.AGENT_ENABLED'],
        'agent/ProotEnvironment.kt': ['WxEnhLocalPluginPolicy.requireAgent()', 'WxEnhLocalPluginPolicy.AGENT_ENABLED'],
        'agent/CodexUpdater.kt': ['WxEnhLocalPluginPolicy.requireAgent()', 'WxEnhLocalPluginPolicy.AGENT_ENABLED'],
        'agent/CodexWebUpdater.kt': ['WxEnhLocalPluginPolicy.requireAgent()', 'WxEnhLocalPluginPolicy.AGENT_ENABLED'],
        'agent/CodexWebServer.kt': ['WxEnhLocalPluginPolicy.requireAgent()'],
        'agent/CodexSettings.kt': ['WxEnhLocalPluginPolicy.requireAgent()'],
        'agent/TerminalFonts.kt': ['WxEnhLocalPluginPolicy.AGENT_ENABLED'],
    }
    for name, values in checks.items():
        source = (SCRIPT / name).read_text()
        for value in values:
            assert value in source, (name, value)
    pages = ROOT / 'app/src/main/java/h/Hchat/ui/miuix/MiuixSettingsPagePages.kt'
    content = pages.read_text().split('fun ScriptPluginSettingsContent(',1)[1].split('fun ScriptPluginManagerPage(',1)[0]
    assert 'onOpenAgent()' not in content and 'onOpenMarket()' not in content
    assert 'ActionRow("插件 Agent"' not in content and 'ActionRow("在线插件"' not in content
    assert 'onEditSource' in content and 'reloadEnabledPlugin' in content
    # Keep user plugins' own public HTTP capabilities rather than switching off all networking.
    http = (SCRIPT / 'ScriptWaBridge.kt').read_text()
    assert 'WxEnhLocalPluginPolicy' not in http
    assert 'fun get(' in http and 'fun post(' in http and 'fun download(' in http
    print('Static boundary checks PASS: closed module services; retained script HTTP.', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    args = parser.parse_args()
    static_boundary_checks()
    compiler_jar = (cached('org.jetbrains.kotlin','kotlin-compiler-embeddable','2.4.20',False)
                    or cached('org.jetbrains.kotlin','kotlin-compiler-embeddable'))
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib','kotlin-script-runtime','kotlin-reflect','kotlin-daemon-embeddable'):
        jar = (cached('org.jetbrains.kotlin',artifact,version,False)
               or cached('org.jetbrains.kotlin',artifact,required=False))
        if jar: compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx','kotlinx-coroutines-core-jvm'),
                             ('org.jetbrains.intellij.deps','trove4j'),('org.jetbrains','annotations')):
        jar=cached(group,artifact,required=False)
        if jar: compiler.append(jar)
    runtime=[cached('org.jetbrains.kotlin','kotlin-stdlib',version),
             local_test_jar(args.junit_jar,'JUNIT_JAR','junit','junit','4.13.2'),
             local_test_jar(args.hamcrest_jar,'HAMCREST_JAR','org.hamcrest','hamcrest-core','1.3')]
    annotations=cached('org.jetbrains','annotations',required=False)
    if annotations: runtime.append(annotations)
    java=shlex.split(os.environ.get('JAVA','java'))
    javac=shlex.split(os.environ.get('JAVAC','javac'))
    with tempfile.TemporaryDirectory(prefix='wxenh-local-plugins-contract-') as directory:
        temp=Path(directory);classes=temp/'classes';classes.mkdir()
        java_sources=[];kotlin_sources=[]
        for name,text in JAVA_STUBS.items():
            path=temp/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text)
            java_sources.append(path)
        for name,text in KOTLIN_STUBS.items():
            path=temp/name;path.write_text(text);kotlin_sources.append(path)
        cp=os.pathsep.join(map(str,[classes]+runtime))
        subprocess.run(javac+['-encoding','UTF-8','-cp',cp,'-d',str(classes)]+list(map(str,java_sources)),check=True)
        kotlin_sources += [SCRIPT/'WxEnhLocalPluginPolicy.kt', SCRIPT/'WxEnhLocalPluginFiles.kt',
                           SCRIPT/'ScriptPluginSettings.kt',
                           ROOT/'scripts/tests/localplugins/WxEnhLocalPluginFilesContractTest.kt']
        subprocess.run(java+['-Xmx512m','-cp',os.pathsep.join(map(str,compiler)),
                            'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect',
                            '-jvm-target','17','-classpath',cp,'-d',str(classes)]
                       +list(map(str,kotlin_sources)),check=True)
        subprocess.run(java+['-cp',cp,'wxenh.LocalPluginSuite',
                            'h.Hchat.hooks.items.script.WxEnhLocalPluginFilesContractTest'],check=True)


if __name__=='__main__':
    main()
