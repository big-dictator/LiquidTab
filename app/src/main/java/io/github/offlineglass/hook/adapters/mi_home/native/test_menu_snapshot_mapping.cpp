#include <stdio.h>
#include <stdlib.h>
#include <initializer_list>
#include "payload/menu_snapshot_mapping.h"
static void require(bool v,const char*s){if(!v){fprintf(stderr,"FAIL %s\n",s);exit(1);}}
static void check(const float*f,float sx,float sy,float tx,float ty,float tw,float th){
 float s[16]{},m[16]{};s[0]=sx;s[5]=sy;s[12]=tx;s[13]=ty;
 require(home_menu_mapping::desktop(f,s,m),"snapshot maps");
 float x=(f[0]-f[2]/2-m[12])/m[0],y=(f[1]-f[3]/2-m[13])/m[5];
 require(x>=-.01f&&y>=-.01f&&x+f[2]/m[0]<=tw+.01f&&y+f[3]/m[5]<=th+.01f,"visible lens is inside its actual input texture");
 require(fabsf(x*m[0]+m[12]-(f[0]-f[2]/2))<.001f&&fabsf(y*m[5]+m[13]-(f[1]-f[3]/2))<.001f,"texture coordinates reconstruct native desktop placement");
}
int main(){
 // Recorded terminal full-screen input and early/closing cropped input.
 float full[]={728,938.746f,550,467.5f};check(full,1,1,-453,-704.996f,1080,2400);
 float crop[]={954.7824f,1183.2626f,96.4352f,21.1555f};check(crop,1,1,-266.5648f,-265.6848f,448,576);
 // Under the old identity mapping this same visible native menu is entirely
 // below/outside its texture: it could not render until the crop grew.
 require(crop[1]-crop[3]/2>576,"fixture reproduces old missing-glass interval");
 for(float scale:{.48f,1.f,2.f})for(float shift:{0.f,600.f,1600.f}){
  float f[]={500+shift,900+shift,100,40};check(f,scale,scale,-120,-130,1000,1000);
 }
 float s[16]{},m[16]{};s[0]=s[5]=1;s[1]=.2f;require(!home_menu_mapping::desktop(crop,s,m),"unsupported shear rejected");puts("PASS full/cropped input, old missing interval, translated and scaled snapshots");
}
