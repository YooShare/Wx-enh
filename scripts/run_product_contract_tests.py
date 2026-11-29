#!/usr/bin/env python3
"""Offline tests of real product catalog, exact QBar policy and manifest process gate."""
from pathlib import Path
import os,subprocess,tempfile
ROOT=Path(__file__).resolve().parents[1]
TOOLCHAIN=ROOT.parent/'toolchain'

def main():
    jars=[TOOLCHAIN/'junit-4.13.2.jar',TOOLCHAIN/'hamcrest-core-1.3.jar']
    for jar in jars:
        if not jar.is_file(): raise SystemExit('Missing local test jar: '+str(jar))
    sources=[
      'app/src/main/java/dev/wxenh/product/FeatureCatalog.java',
      'app/src/main/java/dev/wxenh/scan/ScanSourcePolicy.java',
      'app/src/main/java/dev/yoo/WxEnhHostScope.java',
      'app/src/test/java/dev/wxenh/ProductContractTest.java',
      'app/src/test/java/dev/yoo/WxEnhHostScopeTest.java']
    with tempfile.TemporaryDirectory(prefix='wxenh-product-') as d:
        cp=os.pathsep.join(map(str,[Path(d)]+jars))
        subprocess.run(['javac','-encoding','UTF-8','-cp',cp,'-d',d]+[str(ROOT/p) for p in sources],check=True)
        subprocess.run(['java','-cp',cp,'org.junit.runner.JUnitCore','dev.wxenh.ProductContractTest','dev.yoo.WxEnhHostScopeTest'],check=True)

if __name__=='__main__': main()
