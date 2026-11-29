#include "payload/widget_snapshot_mapping.h"
#include <assert.h>
#include <stdio.h>
#include <initializer_list>
using namespace home_widget_snapshot;
static void near(float a,float b){assert(fabsf(a-b)<.001f);}
int main(){
 float m[4]{};assert(mapping({794,1661,421,421},{210.5,210.5,421,421},m));near(m[0],1);near(m[1],1);near(m[2],583.5);near(m[3],1450.5);
 assert(mapping({1000,2000,800,400},{200,100,400,200},m));near(m[0],2);near(m[1],2);near(m[2],600);near(m[3],1800);
 assert(mapping({1000,2000,800,400},{250,150,400,200},m));near(m[2],500);near(m[3],1700);
 Anchors a;a.viewport(1080,2400);a.observe(1,{794,1661,421,421},153,153);a.observe(1,{794,1661,421,421},153,153);
 a.observe(1,{770,1600,390,390},153,153);assert(a.lookup(1,{210.5,210.5,421,421},153,153,m));near(m[2],583.5);near(m[3],1450.5);
 // A held press is stationary for many frames but is not a new layout.
 for(unsigned i=0;i<30;i++)a.observe(1,{794,1661,399.95f,399.95f},153,153);
 assert(a.lookup(1,{210.5,210.5,421,421},153,153,m));near(m[0],1);near(m[2],583.5);near(m[3],1450.5);
 // The old .25px comparison accepted these spring samples as "settled".
 for(unsigned i=0;i<5;i++)a.observe(1,{794,1661,420.99f,420.99f},153,153);
 assert(a.lookup(1,{210.5,210.5,421,421},153,153,m));near(m[0],1);near(m[2],583.5);
 // A real position change at the intrinsic extent can rebind the anchor.
 a.observe(1,{700,1500,421,421},153,153);a.observe(1,{700,1500,421,421},153,153);
 assert(a.lookup(1,{210.5,210.5,421,421},153,153,m));near(m[2],489.5);near(m[3],1289.5);
 a.observe(2,{300,600,200,100},80,40);assert(a.lookup(2,{100,50,200,100},80,40,m));near(m[2],200);near(m[3],550);
 assert(!a.lookup(3,{210.5,210.5,421,421},153,153,m));assert(!a.lookup(1,{210.5,210.5,421,421},200,100,m));
 a.observe(1,{700,1600,600,300},200,100);assert(a.lookup(1,{300,150,600,300},200,100,m));near(m[2],400);near(m[3],1450);
 a.viewport(1440,3200);assert(!a.lookup(1,{300,150,600,300},200,100,m));
 a.observe(10,{1000,2200,600,400},200,133);assert(a.lookup(10,{300,200,600,400},200,133,m));near(m[2],700);near(m[3],2000);
 assert(!mapping({0,0,0,1},{1,1,2,2},m));assert(!mapping({NAN,0,1,1},{1,1,2,2},m));
 for(unsigned i=1;i<200;i++)a.observe(i+100,{600,1600,300,300},100,100);assert(!a.lookup(10,{300,200,600,400},200,133,m));
 // Calendar capture at native pixel ratio1.5, desktop DPR2.75. A stationary
 // 0.95 press and near-rest fractions must preserve the unpressed crop.
 Anchors calendar;calendar.viewport(1080,2400);Frame rest{540,636.9959716796875f,929,933};
 const float lw=929/2.75f,lh=933/2.75f;
 calendar.observe(77,rest,lw,lh);calendar.observe(77,rest,lw,lh);
 for(unsigned i=0;i<40;i++)calendar.observe(77,{540,636.9959716796875f,929*.95f,933*.95f},lw,lh);
 for(float fraction:{.9999246f,.99997723f})for(unsigned i=0;i<4;i++)calendar.observe(77,{540,636.9959716796875f,929*fraction,933*fraction},lw,lh);
 Frame capture{lw*.75f,lh*.75f,lw*1.5f,lh*1.5f};assert(calendar.lookup(77,capture,lw,lh,m));near(m[0],2.75f/1.5f);near(m[1],2.75f/1.5f);near(m[2],75.5f);near(m[3],170.4959716796875f);
 Frame canonical{};assert(calendar.reference(77,lw,lh,canonical));assert(same(canonical,rest));
 Contour wide{{0,0,162,66},{{22,22},{22,22},{22,22},{22,22}},16,false},restored{};
 Anchors shelf;shelf.viewport(1440,3200);
 shelf.observe(83,{896,1442,485,197},162,66,&wide);
 shelf.observe(83,{896,1442,485,197},162,66,&wide);
 assert(shelf.lookup_contour(83,wide.bounds,restored)&&restored.radii.tl.x==22);
 assert(!shelf.lookup_contour(84,wide.bounds,restored));
 assert(!shelf.lookup_contour(83,{1,0,163,66},restored));
 shelf.observe(83,{896,1442,450,180},150,60);
 assert(!shelf.lookup_contour(83,wide.bounds,restored));
 shelf.viewport(3200,1440);
 assert(!shelf.lookup_contour(83,wide.bounds,restored));
 puts("PASS: snapshot offset, DPR, crop, settled layout, identity, resize, viewport and bounded replacement");
}
