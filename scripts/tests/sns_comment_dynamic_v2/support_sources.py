"""Synthetic host/reflection/scheduler boundaries; never load APK classes."""
SOURCES = {
'com/tencent/mm/protobuf/f.java': r'''
package com.tencent.mm.protobuf;
public abstract class f {
  public f() { fixture.Wire.constructed++; }
  public byte[] toByteArray() throws Exception { return fixture.Wire.encode(this); }
  public abstract int op(int mode, Object[] args);
}
''',
'fixture/Models.java': r'''
package fixture;
public final class Models {
  public static final class Legacy extends com.tencent.mm.protobuf.f {
    public String d,h,reply; public int g,i,m,n; public long q,r;
    public Legacy() {} public final int op(int mode,Object[] args) { return 0; }
  }
  public static final class Renamed extends com.tencent.mm.protobuf.f {
    public String author,words,other; public int kind,born,token,falseId; public long otherId,server;
    public Renamed() {} public final int op(int mode,Object[] args) { return 0; }
  }
  public static final class WrongServer extends com.tencent.mm.protobuf.f {
    public String author,words; public int kind,born,token,server; public long otherId;
    public WrongServer() {} public final int op(int mode,Object[] args) { return 0; }
  }
  public static final class WrongLocal extends com.tencent.mm.protobuf.f {
    public String author,words; public int kind,born; public long token,server;
    public WrongLocal() {} public final int op(int mode,Object[] args) { return 0; }
  }
  public static class WrongShape extends com.tencent.mm.protobuf.f {
    public String author,words; public int kind,born,token; public long server;
    public WrongShape() {} public final int op(int mode,Object[] args) { return 0; }
    public void writeDatabase() {}
  }
}
''',
'fixture/RawSnsObject.java':r'''
package fixture;
public final class RawSnsObject {public java.util.LinkedList CommentUserList=new java.util.LinkedList();}
''',
'fixture/Wire.java': r'''
package fixture;
import java.io.*;import java.lang.reflect.*;import java.nio.charset.StandardCharsets;import java.util.*;
import java.util.concurrent.CancellationException;
public final class Wire {
  public static int serialized,constructed; public static String behavior="ok"; public static Runnable during;
  public static final Map<Class<?>,Map<String,Integer>> mappings=new HashMap<>();
  public static void map(Class<?> type,String... pairs){Map<String,Integer> m=new LinkedHashMap<>();for(String p:pairs){String[] x=p.split(":");m.put(x[0],Integer.valueOf(x[1]));}mappings.put(type,m);}
  public static void reset(){serialized=0;constructed=0;behavior="ok";during=null;}
  static void v(ByteArrayOutputStream out,long x){while((x&~127L)!=0){out.write((int)(x&127)|128);x>>>=7;}out.write((int)x);}
  public static byte[] encode(Object node)throws Exception{
    serialized++;if(during!=null){Runnable r=during;during=null;r.run();}
    if(behavior.equals("throw"))throw new IOException("synthetic serializer failure");
    if(behavior.equals("cancel"))throw new CancellationException("synthetic cancel");
    if(behavior.equals("interrupt"))throw new InterruptedException("synthetic interrupt");
    if(behavior.equals("oversize"))return new byte[17000];
    if(behavior.equals("malformed"))return new byte[]{0x2a,(byte)0xff};
    if(behavior.equals("empty"))return new byte[0];
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    for(Map.Entry<String,Integer> e:mappings.get(node.getClass()).entrySet()){
      int tag=e.getValue();if(behavior.equals("missing")&&tag==12)continue;
      Object value=node.getClass().getField(e.getKey()).get(node);
      int count=behavior.equals("duplicate")&&tag==5?2:1;
      for(int i=0;i<count;i++){
        if(value instanceof String){byte[] b=((String)value).getBytes(StandardCharsets.UTF_8);v(out,(tag<<3)|2);v(out,b.length);out.write(b);}
        else if(value instanceof Number){v(out,tag<<3);v(out,((Number)value).longValue());}
      }
    }
    return out.toByteArray();
  }
}
''',
'com/tencent/mm/protocal/protobuf/SnsObject.java':r'''
package com.tencent.mm.protocal.protobuf;
import java.util.LinkedList;
public final class SnsObject { public LinkedList<fixture.Models.Renamed> CommentUserList=new LinkedList<>(); }
''',
'dev/yoo/utils/KavaReflector.java':r'''
package dev.yoo.utils;
import java.lang.reflect.*;import java.util.*;
public final class KavaReflector {
 public static Class<?> snsOverride;
 public static Class<?> loadClass(String n,ClassLoader l){if(n.equals("com.tencent.mm.protocal.protobuf.SnsObject")&&snsOverride!=null)return snsOverride;try{return Class.forName(n,false,l);}catch(Throwable e){return null;}}
 public static List<Field> declaredFields(Class<?> c){return Arrays.asList(c.getDeclaredFields());}
 public static List<Method> declaredMethods(Class<?> c){return Arrays.asList(c.getDeclaredMethods());}
 public static List<Constructor<?>> declaredConstructors(Class<?> c){return Arrays.asList(c.getDeclaredConstructors());}
 public static Constructor<?> findConstructor(Class<?> c,Class<?>... p){try{return c.getDeclaredConstructor(p);}catch(Throwable e){return null;}}
 public static Field findDeclaredField(Class<?> c,String n){try{return c.getDeclaredField(n);}catch(Throwable e){return null;}}
 public static Method findDeclaredMethod(Class<?> c,String n,Class<?>... p){try{return c.getDeclaredMethod(n,p);}catch(Throwable e){return null;}}
 public static Method findMethodRecursive(Class<?> c,String n,Class<?>...p){for(;c!=null;c=c.getSuperclass()){Method m=findDeclaredMethod(c,n,p);if(m!=null)return m;}return null;}
 public static Object newInstanceOrThrow(Constructor<?> c,Object...p)throws Exception{return c.newInstance(p);}
 public static Object invokeOrThrow(Method m,Object o,Object...p)throws Exception{return m.invoke(o,p);}
 public static Object faultyReceiver;public static final Map<String,Object> faultyReads=new HashMap<>();
 public static final List<String> writes=new ArrayList<>();
 public static Object readField(Field f,Object o){if(o==faultyReceiver&&faultyReads.containsKey(f.getName()))return faultyReads.get(f.getName());try{return f.get(o);}catch(Throwable e){return null;}}
 public static boolean writeField(Field f,Object o,Object v){try{f.set(o,v);writes.add(f.getName());return true;}catch(Throwable e){return false;}}
}
''',
'dev/yoo/utils/HLog.java':r'''
package dev.yoo.utils;
public final class HLog {public static int errors;public static void e(String s,Throwable e){errors++;}}
''',
'android/content/SharedPreferences.java':r'''
package android.content;
public interface SharedPreferences {
 String getString(String key,String fallback);Editor edit();
 interface Editor {Editor remove(String key);Editor putString(String key,String value);void apply();}
}
''',
'dev/yoo/dexkit/MemoryPrefs.java':r'''
package dev.yoo.dexkit;
import android.content.SharedPreferences;import java.util.*;
public final class MemoryPrefs implements SharedPreferences, SharedPreferences.Editor {
 public final Map<String,String> values=new HashMap<>();
 public String getString(String k,String d){return values.getOrDefault(k,d);}public Editor edit(){return this;}
 public Editor remove(String k){values.remove(k);return this;}public Editor putString(String k,String v){values.put(k,v);return this;}public void apply(){}
}
''',
'dev/yoo/dexkit/DexMethodCache.java':r'''
package dev.yoo.dexkit;
import android.content.SharedPreferences;
public final class DexMethodCache {
 public static String key="full-runtime-apk1-update1-loader1";public static final MemoryPrefs store=new MemoryPrefs();
 public static String runtimeKey(Object context,ClassLoader loader,String schema){return key.isEmpty()?"":key+"|"+schema;}
 public static SharedPreferences prefs(Object context,String name){return store;}
}
''',
'dev/yoo/hooks/core/FeatureContext.java':r'''
package dev.yoo.hooks.core;
public final class FeatureContext {
 private final ClassLoader loader;public FeatureContext(ClassLoader l){loader=l;}
 public Object hostContext(){return this;}public ClassLoader hostClassLoader(){return loader;}
}
'''
}
