#include "payload/widget_timing_policy.h"
#include <cassert>
#include <cmath>
using namespace home_widget_timing;
int main(){
 double last=-1;
 for(int i=0;i<=1000;i++){double a=i/1000.,b=closing_alpha(a);assert(b>=last&&b<=a&&b>=0);last=b;}
 assert(closing_alpha(0)==0&&closing_alpha(1)==1);
 assert(std::abs(closing_alpha(.5)-.375)<1e-10);
 Handoffs h;Key a{1,2,3},b{1,2,4},other{2,2,3};
 assert(!h.source(a,0,false,1)); // Enabling inside an app must not expose source.
 h.source(a,1,true,10);assert(h.source(a,1,false,11));
 h.emitted(a,11);assert(h.source(a,1,false,11));assert(h.source(a,1,false,12));h.emitted(a,12,true);assert(!h.source(a,1,false,12));
 h.source(a,2,true,20);assert(h.source(a,2,false,21));assert(h.source(a,2,false,32));assert(!h.source(a,2,false,33));
 h.source(b,1,true,30);h.source(other,1,true,30);h.emitted(a,31);
 assert(h.source(b,1,false,31)&&h.source(other,1,false,31));
 assert(!h.source(b,2,false,32)); // A replaced transition never inherits a hold.
 h.clear();assert(!h.source(other,1,false,33));
 for(int i=0;i<300;i++){Key k{1,i,i+1};h.source(k,i,true,40);assert(h.source(k,i,false,41));}
}
