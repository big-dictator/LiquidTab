#include "payload/dock_position_listener.h"
#include <cassert>
#include <map>
#include <initializer_list>
struct Object {unsigned cid;std::map<int,uintptr_t> refs;std::map<int,unsigned> sizes;uintptr_t code;};
struct Heap {
 uintptr_t nil=0;std::map<uintptr_t,Object> objects;
 bool object(uintptr_t p)const{return objects.count(p);}
 unsigned cid(uintptr_t p)const{return object(p)?objects.at(p).cid:0;}
 uintptr_t ref(uintptr_t p,int off)const{auto& r=objects.at(p).refs;auto v=r.find(off);return v==r.end()?nil:v->second;}
 unsigned size(uintptr_t p,int off)const{return objects.at(p).sizes.at(off);}
 uintptr_t entry(uintptr_t p)const{return objects.at(p).code;}
 uintptr_t add(unsigned cid,std::initializer_list<std::pair<const int,uintptr_t>> refs={},std::initializer_list<std::pair<const int,unsigned>> sizes={},uintptr_t code=0){uintptr_t p=objects.size()+1;objects.emplace(p,Object{cid,refs,sizes,code});return p;}
};
int main(){
 const home_dock_listener::Contract c{57,29,3960,0xabcdef,123};Heap h;
 auto owner=h.add(4126),grid=h.add(5000);
 auto ctx=h.add(c.context,{{15,owner},{19,grid}},{{7,2}});
 auto callback=h.add(c.closure,{{23,ctx}},{},c.entry);
 // Actual everAll: dispose -> Context(callback, subscriptions).
 auto subs=h.add(90,{},{{11,300}});
 auto allctx=h.add(c.context,{{15,callback},{19,subs}},{{7,2}});
 auto dispose=h.add(c.closure,{{23,allctx}},{},c.dispose_entry);
 auto worker=h.add(c.worker,{{7,dispose}});
 auto unrelated=h.add(c.closure,{{23,allctx}},{},456);
 auto unrelated_worker=h.add(c.worker,{{7,unrelated}});
 auto backing=h.add(90,{{15,worker},{19,unrelated_worker}},{{11,4}});
 auto workers=h.add(92,{{15,backing}},{{11,4}});
 auto r=home_dock_listener::find(workers,owner,c,h);assert(r.callback==callback&&r.matches==1&&!r.incomplete);
 // Repeated references to one registered callback remain one candidate.
 h.objects.at(allctx).refs[11]=allctx;
 assert(home_dock_listener::find(workers,owner,c,h).callback==callback);
 assert(home_dock_listener::find(workers,grid,c,h).callback==h.nil);
 auto other=h.add(c.closure,{{23,ctx}},{},c.entry);
 auto another_retention=h.add(c.context,{{15,other},{19,subs}},{{7,2}});
 auto another_dispose=h.add(c.closure,{{23,another_retention}},{},c.dispose_entry);
 h.objects.at(unrelated_worker).refs[7]=another_dispose;
 r=home_dock_listener::find(workers,owner,c,h);assert(r.callback!=h.nil&&r.matches==2);
 auto othergrid=h.add(5000),otherctx=h.add(c.context,{{15,owner},{19,othergrid}},{{7,2}});h.objects.at(other).refs[23]=otherctx;
 r=home_dock_listener::find(workers,owner,c,h);assert(r.callback==h.nil&&r.matches==2);
 h.objects.at(unrelated_worker).refs[7]=unrelated;
 // Recreated worker graph binds again; no pointer is cached by the finder.
 auto newworker=h.add(c.worker,{{7,dispose}});h.objects.at(backing).refs[15]=newworker;
 assert(home_dock_listener::find(workers,owner,c,h).callback==callback);
 // Unknown model fields are never followed; malformed container fails closed.
 h.objects.at(newworker).cid=6000;assert(home_dock_listener::find(workers,owner,c,h).callback==h.nil);
 h.objects.at(newworker).cid=c.worker;h.objects.at(workers).sizes[11]=258;
 r=home_dock_listener::find(workers,owner,c,h);assert(r.callback==h.nil&&r.incomplete);
}
