package io.github.offlineglass.hook.adapters.netease;

import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.zip.*;
import java.lang.reflect.*;

/** Resolve only on a manager edit, on a worker. Never guess a settings argument by ordinal. */
final class NeteaseSettingsIndex {
    final String owner, name;
    final int notes, search, count;
    private NeteaseSettingsIndex(String owner, String name, int notes, int search, int count) {
        this.owner = owner.substring(1, owner.length()-1).replace('/', '.');
        this.name = name;
        this.notes = notes;
        this.search = search;
        this.count = count;
    }

    boolean save(ClassLoader loader, int changed, int hidden) throws Exception {
        Class<?> target = Class.forName(owner, false, loader);
        Method match = null;
        for (Method m : target.getDeclaredMethods()) {
            if (!m.getName().equals(name) || !Modifier.isStatic(m.getModifiers()) ||
                m.getReturnType()!=boolean.class || m.getParameterCount()!=count) continue;
            Class<?>[] args = m.getParameterTypes();
            if (args[notes]!=Boolean.class || args[search]!=Boolean.class) continue;
            boolean boxed = true;
            for (Class<?> t : args) if (t!=Boolean.class && t!=Integer.class) boxed=false;
            if (!boxed) continue;
            if (match!=null) throw new IOException("ambiguous native settings overload");
            match=m;
        }
        if (match==null) throw new IOException("native settings signature changed");
        Object[] args = new Object[count];
        if ((changed & 2)!=0) args[search]=(hidden & 2)==0;
        if ((changed & 4)!=0) args[notes]=(hidden & 4)==0;
        match.setAccessible(true);
        return Boolean.TRUE.equals(match.invoke(null, args));
    }

    static NeteaseSettingsIndex resolve(String apk) throws IOException {
        List<NeteaseSettingsIndex> hits=new ArrayList<>();
        try (ZipFile zip=new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries=zip.entries();
            while(entries.hasMoreElements()) {
                ZipEntry e=entries.nextElement();
                if (!e.getName().matches("classes[0-9]*\\.dex")) continue;
                if (e.getSize()<112 || e.getSize()>64*1024*1024) throw new IOException("DEX size");
                byte[] data=new byte[(int)e.getSize()];
                try(DataInputStream in=new DataInputStream(zip.getInputStream(e))) { in.readFully(data); }
                new Dex(data).find(hits);
            }
        }
        if(hits.size()!=1) throw new IOException("native tab update contracts: "+hits.size());
        return hits.get(0);
    }

    private static final class Dex {
        final ByteBuffer b;
        Dex(byte[] bytes) { b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }
        int u(int p) {return b.getShort(p)&65535;}
        int i(int p) {return b.getInt(p);}
        int leb() {
            int result=0;
            for(int shift=0;shift<35;shift+=7) {
                int v=b.get()&255;
                result|=(v&127)<<shift;
                if(v<128)return result;
            }
            throw new IllegalArgumentException("DEX varint");
        }
        String string(int index) {
            int pos=i(i(60)+4*index);
            while(b.get(pos++)<0) {}
            int end=pos;
            while(b.get(end)!=0)end++;
            return new String(b.array(),pos,end-pos,java.nio.charset.StandardCharsets.UTF_8);
        }
        int id(String key) {
            int lo=0,hi=i(56);
            while(lo<hi) {
                int mid=(lo+hi)>>>1;
                int c=string(mid).compareTo(key);
                if(c==0)return mid;
                if(c<0)lo=mid+1; else hi=mid;
            }
            return -1;
        }
        String type(int index) {return string(i(i(68)+index*4));}
        boolean call(int p,String owner,String name) {
            int ref=u(p+2);
            if(ref>=i(88))return false;
            int m=i(92)+ref*8;
            return type(u(m)).equals(owner) && string(i(m+4)).equals(name);
        }
        void find(List<NeteaseSettingsIndex> hits) {
            int route=id("user/setting/update"), note=id("showNoteAtBottomTab"), search=id("showSearchAtBottomTab");
            if(route<0 || note<0 || search<0)return;
            for(int k=0;k<i(96);k++) {
                int data=i(i(100)+32*k+24);
                if(data==0)continue;
                b.position(data);
                int fields=leb()+leb(), direct=leb();
                leb();
                for(int j=0;j<fields;j++){leb();leb();}
                int index=0;
                for(int j=0;j<direct;j++) {
                    index+=leb();
                    int flags=leb(), code=leb();
                    if((flags&8)==0 || code==0 || u(code+2)<2 || u(code+2)>64)continue;
                    int m=i(92)+8*index, proto=i(76)+12*u(m+2), params=i(proto+8);
                    if(params==0 || i(params)!=u(code+2) || !type(i(proto+4)).equals("Z"))continue;
                    int n=i(params),start=code+16,end=start+2*i(code+12);
                    if(end-start<80 || end-start>65536)continue;
                    int a=-1,s=-1;
                    boolean update=false,commit=false;
                    for(int p=start;p+6<=end;p+=2) {
                        int op=u(p)&255;
                        if(op==0x72 && update && call(p,"Landroid/content/SharedPreferences$Editor;","apply"))commit=true;
                        if(op!=0x1a && op!=0x1b)continue;
                        int key=op==0x1a?u(p+2):i(p+2);
                        int q=p+(op==0x1a?4:6);
                        if(key==route && q+6<=end && (u(q)&255)==0x71 && a>=0 && s>=0)update=true;
                        if((key!=note && key!=search) || q+10>end)continue;
                        // const-string key; if-eqz boxedArgument; invoke-virtual/range Boolean.booleanValue
                        int reg=u(q)>>>8, arg=reg-u(code)+n;
                        if((u(q)&255)!=0x38 || arg<0 || arg>=n || u(q+4)!=0x174 || u(q+8)!=reg ||
                            !call(q+4,"Ljava/lang/Boolean;","booleanValue") ||
                            !type(u(params+4+arg*2)).equals("Ljava/lang/Boolean;"))continue;
                        for(int r=q+10;r+6<=Math.min(end,q+64);r+=2) {
                            if((u(r)&255)!=0x72 || ((u(r+4)>>4)&15)!=(u(p)>>>8) ||
                                !call(r,"Ljava/util/Map;","put")) continue;
                            if(key==note)a=arg; else s=arg;
                            break;
                        }
                    }
                    if(commit && a!=s) hits.add(new NeteaseSettingsIndex(type(u(m)),string(i(m+4)),a,s,n));
                }
            }
        }
    }
}
