#include "payload/widget_replay_policy.h"
#include <assert.h>
#include <stdio.h>
using namespace home_widget_replay;
template<class T> void put(unsigned char*p,size_t at,T value){memcpy(p+at,&value,sizeof(value));}
struct Filter{uintptr_t vt;int role;};
static int owner(void*p){return static_cast<Filter*>(p)->role;}
struct List {
 unsigned char header[136]{},ops[256]{};size_t indices[8]{};size_t used=0,count=0;
 List(){put(header,0,uintptr_t(111));put(header,16,ops);put(header,40,indices);}
 void add(unsigned type,void*child=nullptr){size_t size=type==82?88:24;indices[count++]=used;put(ops,used,type);if(type==82)put(ops,used+40,child);if(type==126)put(ops,used+16,child);used+=size;put(header,24,used);put(header,48,indices+count);}
};
static Inspection inspect(List&v){Inspection i;const void*stack[16]{};home_widget_replay::inspect(v.header,{111,222,82,126},owner,i,stack);return i;}
int main(){
 Filter widget{222,16},folder{222,1},unknown{222,0};
 List leaf;leaf.add(82,&widget);assert(owned(inspect(leaf)));
 List root;root.add(126,leaf.header);assert(owned(inspect(root)));
 List mixed;mixed.add(82,&widget);mixed.add(82,&folder);assert(!owned(inspect(mixed)));
 List unbound;unbound.add(82,&unknown);assert(!owned(inspect(unbound)));
 List cycle;cycle.add(126,cycle.header);assert(!owned(inspect(cycle)));
 List overflow;overflow.add(82,&widget);put(overflow.header,48,overflow.indices+3000);assert(!owned(inspect(overflow)));
 List bad;bad.add(999);assert(!owned(inspect(bad)));
 List truncated;truncated.add(82,&widget);put(truncated.header,24,size_t(16));assert(!owned(inspect(truncated)));
 Cache c;bool result=true;c.put(123,1,0,false);assert(c.find(123,1,0,result)&&!result);assert(!c.find(123,2,0,result));assert(!c.find(123,1,1,result));c.put(123,2,0,true);assert(c.find(123,2,0,result)&&result);
 for(unsigned n=0;n<1000;n++)c.put(500+n,500+n,0,true);assert(!c.find(123,1,0,result));
 puts("PASS 12 retained-list ownership, ambiguity, bounds, cycle, negative cache and rebinding checks");
}
