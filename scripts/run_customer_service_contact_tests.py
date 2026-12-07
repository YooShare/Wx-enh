#!/usr/bin/env python3
"""Execute the production customer-service reader and its generated SQL against synthetic SQLite.

No Gradle, host APK execution, account data, network or real message sending.
"""
from pathlib import Path
import os
import sqlite3
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT.parent / '.dev-tools'
PROD = ROOT / 'app/src/main/java/dev/yoo'
JAVA = r'''
package dev.yoo.hooks.api.contact;
import dev.yoo.compat.CustomerServiceContactContract;
import java.util.*;

public class CustomerServiceReaderSuite {
    static int checks;
    static void check(boolean v, String m) { checks++; if (!v) throw new AssertionError(m); }
    static Set<String> names(String... s) { return new HashSet<>(Arrays.asList(s)); }
    static Map<String,Object> row(String username) { Map<String,Object> r=new HashMap<>(); r.put("username",username); return r; }
    static List<Map<String,Object>> schema(String... names) {
        List<Map<String,Object>> rows=new ArrayList<>();
        for(String name:names) { Map<String,Object> r=new HashMap<>();r.put("name",name);rows.add(r); }
        return rows;
    }
    static CustomerServiceContactReader.Plan plan(String kind) {
        Set<String> conv=names("username","parentref","flag","conversationtime");
        Set<String> profiles=kind.equals("full")?names("username","nickname","bigheadimg","smallheadimg"):names();
        Set<String> contacts=kind.equals("none")?names():names("username","nickname","conremark","alias");
        if(kind.equals("minimal")) {conv=names("username","parentref");contacts=names();}
        return CustomerServiceContactReader.plan(conv,profiles,contacts);
    }
    public static void main(String[] args) throws Exception {
        if(args.length>0) {
            CustomerServiceContactReader.Plan p=plan(args[0]);
            System.out.println(p.sql);for(String a:p.args)System.out.println(a);return;
        }
        for(String name:new String[]{"support_a@kefu.openim","support_b@kefu.openim"})
            check(CustomerServiceContactContract.isCustomerService(name),"real child suffix");
        for(String name:new String[]{"opencustomerservicemsg","staff@openim","group@chatroom","gh_synthetic","@kefu.openim","name@kefu.openim.evil"," name@kefu.openim","name@kefu.openim\n",""})
            check(!CustomerServiceContactContract.isCustomerService(name),"not a customer-service talker: "+name);
        check(!CustomerServiceContactContract.isCustomerService(null),"null classifier");
        int[] queries={0};
        List<Map<String,Object>> loaded=CustomerServiceContactReader.read((sql,binds)->{
            queries[0]++;
            if(sql.equals("PRAGMA table_info(rconversation)"))return schema("username","parentRef","conversationTime","flag");
            if(sql.equals("PRAGMA table_info(OpenIMKefuContact)"))return schema("username","nickname","bigHeadImg","smallHeadImg");
            if(sql.equals("PRAGMA table_info(rcontact)"))return schema("username","nickname","conRemark","alias");
            check(sql.contains("c.parentRef=?") && sql.contains("c.username LIKE ?"),"verified native folder and suffix query");
            check(Arrays.equals(binds,new String[]{"opencustomerservicemsg","%@kefu.openim"}),"bound query values");
            check(!sql.contains("SELECT *")&&!sql.contains("content")&&!sql.contains("digest")&&!sql.contains("lvbuff"),"no message bodies or profile blobs");
            Map<String,Object> a=row("support_a@kefu.openim");a.put("nickname","Synthetic service");
            return Arrays.asList(a,row("opencustomerservicemsg"),row("staff@openim"),row("support_a@kefu.openim"),row("support_b@kefu.openim"));
        });
        check(queries[0]==4,"three schema probes and one bounded-source list query");
        check(loaded.size()==2,"bad identities/aggregate rejected and duplicate IDs removed");
        check(loaded.get(0).get("nickname").equals("Synthetic service"),"first native record metadata preserved");
        check(loaded.get(1).get("username").equals("support_b@kefu.openim"),"native order preserved");
        int[] unavailable={0};
        check(CustomerServiceContactReader.read((sql,binds)->{unavailable[0]++;return schema("username");}).isEmpty(),"missing folder column disables only this source");
        check(unavailable[0]==1,"unsupported schema never runs an invalid select");
        boolean propagated=false;
        try { CustomerServiceContactReader.read((sql,binds)->{throw new IllegalStateException("synthetic unavailable DB");}); }
        catch(IllegalStateException expected){propagated=true;}
        check(propagated,"DB exception reaches source-specific API boundary");
        check(!plan("none").sql.contains("LEFT JOIN rcontact")&&!plan("none").sql.contains("OpenIMKefuContact"),"missing optional tables are not queried");
        check(plan("minimal").sql.endsWith("ORDER BY c.username"),"missing optional sort columns do not form invalid SQL");
        // No negative schema cache: a later account/store readiness check can recover.
        check(CustomerServiceContactReader.read((sql,binds)->{
            if(sql.startsWith("PRAGMA"))return schema("username","parentRef");
            return Arrays.asList(row("later@kefu.openim"));
        }).size()==1,"later valid schema recovers without stale miss cache");
        System.out.println("Customer-service production reader: "+checks+" assertions PASS");
    }
}
'''


def run(command):
    return subprocess.run(list(map(str, command)), cwd=ROOT, check=True, capture_output=True,
                          encoding='utf-8', errors='replace', timeout=90).stdout


def sql_cases(java, classes):
    checks = 0
    for mode in ('full', 'fallback', 'none', 'minimal'):
        output = run([java, '-cp', classes, 'dev.yoo.hooks.api.contact.CustomerServiceReaderSuite', mode])
        sql, *args = output.splitlines()
        db = sqlite3.connect(':memory:')
        db.row_factory = sqlite3.Row
        db.execute('CREATE TABLE rconversation(username TEXT PRIMARY KEY,parentRef TEXT,flag INTEGER,conversationTime INTEGER)')
        conversations = [
            ('a@kefu.openim','opencustomerservicemsg',0,10),
            ('b@kefu.openim','opencustomerservicemsg',2,3),
            ('missing@kefu.openim','opencustomerservicemsg',0,5),
            ('elsewhere@kefu.openim','another_folder',0,30),
            ('ordinary_friend','opencustomerservicemsg',0,40),
            ('opencustomerservicemsg','',0,50),
            ('staff@openim','opencustomerservicemsg',0,60),
        ]
        db.executemany('INSERT INTO rconversation VALUES(?,?,?,?)', conversations)
        if mode in ('full', 'fallback'):
            db.execute('CREATE TABLE rcontact(username TEXT PRIMARY KEY,nickname TEXT,conRemark TEXT,alias TEXT)')
            db.execute("INSERT INTO rcontact VALUES('a@kefu.openim','Mirror name','Saved remark','service_alias')")
        if mode == 'full':
            db.execute('CREATE TABLE OpenIMKefuContact(username TEXT PRIMARY KEY,nickname TEXT,bigHeadImg TEXT,smallHeadImg TEXT)')
            db.executemany('INSERT INTO OpenIMKefuContact VALUES(?,?,?,?)', [
                ('a@kefu.openim','Native service','synthetic-large','synthetic-small'),
                ('b@kefu.openim','','',''),
                ('no_conversation@kefu.openim','Old contact','',''),
            ])
        rows = [dict(row) for row in db.execute(sql, args)]
        assert {row['username'] for row in rows} == {'a@kefu.openim','b@kefu.openim','missing@kefu.openim'}
        checks += 1
        if mode != 'minimal':
            assert [row['username'] for row in rows] == ['b@kefu.openim','a@kefu.openim','missing@kefu.openim']
            checks += 1
        a = next(row for row in rows if row['username'] == 'a@kefu.openim')
        assert a['nickname'] == ('Native service' if mode == 'full' else 'Mirror name' if mode == 'fallback' else 'a@kefu.openim')
        assert a['type'] == 0 and a['encryptUsername'] == ''
        checks += 2
        if mode == 'full':
            assert a['avatarUrl'] == 'synthetic-large' and a['avatarBackupUrl'] == 'synthetic-small'
            assert a['conRemark'] == 'Saved remark' and a['alias'] == 'service_alias'
            checks += 2
        assert next(row for row in rows if row['username'] == 'missing@kefu.openim')['nickname'] == 'missing@kefu.openim'
        checks += 1
        db.close()
    print(f'Production-generated customer-service SQL on real in-memory SQLite: {checks} checks PASS', flush=True)


def main():
    jhome = Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    suffix = '.exe' if os.name == 'nt' else ''
    java, javac = jhome / ('bin/java'+suffix), jhome / ('bin/javac'+suffix)
    scratch = TOOLS / 'research/customer-service-tests'
    scratch.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='reader-', dir=scratch) as path:
        path = Path(path)
        source = path / 'CustomerServiceReaderSuite.java'
        source.write_bytes(JAVA.encode('utf-8'))
        classes = path / 'classes'; classes.mkdir()
        run([javac, '-encoding', 'UTF-8', '--release', '17', '-d', classes,
             PROD / 'compat/CustomerServiceContactContract.java',
             PROD / 'hooks/api/contact/CustomerServiceContactReader.java', source])
        print(run([java, '-cp', classes, 'dev.yoo.hooks.api.contact.CustomerServiceReaderSuite']).strip(), flush=True)
        sql_cases(java, classes)


if __name__ == '__main__':
    main()
