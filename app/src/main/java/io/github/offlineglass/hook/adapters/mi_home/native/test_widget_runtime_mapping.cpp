#include <initializer_list>
#include "payload/widget_runtime_mapping.h"
#include <cassert>
using namespace home_widget_runtime;
void near(float a,float b){assert(fabsf(a-b)<.002f);}
int main(){
 float frame[4]={794,1661,421,421},sm[16]{},anchor[4]={1,1,0,0};sm[0]=sm[5]=sm[10]=sm[15]=1;sm[12]=-583.5;sm[13]=-1450.5;Mapping m{};
 assert(resolve(frame,sm,anchor,m));near(m.offset[0],-583.5);near(m.offset[1],-1450.5);near(m.sample[2],0);near(m.sample[3],0);
 sm[12]=-.5;sm[13]=0;assert(resolve(frame,sm,anchor,m));near(m.offset[0],-.5);near(m.offset[1],0);near(m.sample[2],583);near(m.sample[3],1450.5);near(m.lens[0],421);
 float capture[4]={210.5,210.5,421,421};anchor[2]=583.5;anchor[3]=1450.5;sm[12]=0;assert(resolve(capture,sm,anchor,m));near(m.offset[0],0);near(m.sample[2],583.5);near(m.sample[3],1450.5);
 sm[0]=sm[5]=2;assert(resolve(capture,sm,anchor,m));near(m.lens[0],210.5);near(m.sample[0],2);near(m.scale,.5);
 sm[0]=0;assert(!resolve(frame,sm,anchor,m));sm[0]=2;sm[1]=.2;assert(!resolve(frame,sm,anchor,m));sm[1]=0;sm[12]=NAN;assert(!resolve(frame,sm,anchor,m));
 // Device reproducer:929x933 card crosses left viewport edge by124.5px.
 float identity[]={1,1,0,0};float slide[]={340,892.9959716796875f,929,933};float clipped[16]{};clipped[0]=clipped[5]=1;clipped[13]=-426.4960021972656f;
 assert(resolve(slide,clipped,identity,m));near(m.offset[0],124.5f);near(m.sample[2],0);near(m.lens[0],929);
 // viewport0 lies inside the lens, not on its refracting edge.
 near(m.sample[0]*100+m.sample[2],100);
 float both[]={340,300,929,933};clipped[13]=0;assert(resolve(both,clipped,identity,m));near(m.offset[0],124.5f);near(m.offset[1],166.5f);near(m.sample[2],0);near(m.sample[3],0);
}
