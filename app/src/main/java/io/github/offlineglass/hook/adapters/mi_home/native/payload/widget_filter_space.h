#pragma once
#include <math.h>
#include <initializer_list>
namespace home_widget_filter_space {
inline bool axis(const float*m){
 for(unsigned i=0;i<16;i++)if(!isfinite(m[i]))return false;
 // z is zero on the widget plane. Normalize by its homogeneous weight;
 // an independent Z transform or equivalent homogeneous matrix is harmless.
 if(m[15]<.0001f)return false;
 for(unsigned i:{1u,3u,4u,7u})if(fabsf(m[i]/m[15])>.0001f)return false;
 return m[0]>0&&m[5]>0;
}
inline float component(const float*m,unsigned i){return m[i]/m[15];}
struct Mapping{float lens[2],offset[2],desktop[4],scale,axes[2];};
// Native SetEffectTransform supplies LOCAL FILTER -> CURRENT PASS. Snapshot
// supplies INPUT TEXEL -> CURRENT PASS. Display-list Canvas supplies LOCAL
// FILTER -> DESKTOP. Do not cancel Entity from Snapshot: an offscreen press
// input is already a cropped texture, rather than a desktop-sized image.
inline bool resolve(const float*local,const float*canvas,const float*effect,
                    const float*snapshot,const float*anchor,Mapping&out){
 if(!axis(canvas)||!axis(effect)||!axis(snapshot))return false;
 for(unsigned i=0;i<4;i++)if(!isfinite(local[i])||!isfinite(anchor[i]))return false;
 if(local[2]<=0||local[3]<=0||anchor[0]<=0||anchor[1]<=0)return false;
 for(unsigned a=0;a<2;++a){
  const unsigned d=a?5:0,t=12+a;
  const float c=component(canvas,d),e=component(effect,d),s=component(snapshot,d);
  if(!isfinite(c)||!isfinite(e)||!isfinite(s)||fminf(c,fminf(e,s))<.0001f)return false;
  const float pass_origin=component(effect,t),texture_origin=component(snapshot,t);
  out.axes[a]=e/s;
  out.lens[a]=local[2+a]*out.axes[a];
  out.offset[a]=(texture_origin-pass_origin-e*local[a])/s;
  out.desktop[a]=c*s/e*anchor[a];
  out.desktop[a+2]=(component(canvas,t)+c*(texture_origin-pass_origin)/e)*anchor[a]+anchor[a+2];
  if(!isfinite(out.lens[a])||!isfinite(out.offset[a])||
     !isfinite(out.desktop[a])||!isfinite(out.desktop[a+2]))return false;
 }
 out.scale=fminf(out.axes[0],out.axes[1]);
 return true;
}
inline bool resolve_viewport(const float*local,const float*canvas,const float*effect,
                             const float*snapshot,const float*anchor,Mapping&out){
 if(!resolve(local,canvas,effect,snapshot,anchor,out))return false;
 // A backdrop input is clipped at the viewport origin before GetSnapshot.
 // EffectTransform retains filter scale, not the clipped desktop prefix;
 // Snapshot translation stops at zero on that axis. Keep the COMPLETE lens
 // and move its clipped portion outside the input, rather than stretching the
 // visible texture to the complete lens. Cancel exactly the same displacement
 // from desktop sampling. This is the accepted widget_runtime_mapping rule
 // expressed in native filter/input coordinates; it also applies above y=0.
 for(unsigned axis=0;axis<2;axis++){
  unsigned d=axis?5:0,t=axis?13:12;
  const float c=component(canvas,d);
  const float clipped=fminf(c*local[axis]+component(canvas,t),0.f);
  const float input_prefix=clipped*out.axes[axis]/c;
  out.offset[axis]-=input_prefix;
  out.desktop[axis+2]-=input_prefix*out.desktop[axis];
 }
 return true;
}

// The drag overlay rotates in the widget plane. The input remains an
// axis-aligned texture, while the lens and its native contour rotate with it.
struct Plane {
 float xx,xy,yx,yy,x,y;
};
inline bool plane(const float*m,Plane&out){
 for(unsigned i=0;i<16;i++)if(!isfinite(m[i]))return false;
 if(m[15]<.0001f||fabsf(component(m,3))>.0001f||fabsf(component(m,7))>.0001f)return false;
 out={component(m,0),component(m,4),component(m,1),component(m,5),component(m,12),component(m,13)};
 const float det=out.xx*out.yy-out.xy*out.yx;
 return isfinite(det)&&det>.000001f;
}
struct TiltedMapping {
 float lens[2],localOffset[2],textureToLocal[4],desktopOrigin[2],textureToDesktop[4],scale;
};
inline bool resolve_tilted(const float*local,const float*canvas,const float*effect,
                           const float*snapshot,const float*anchor,TiltedMapping&out){
 Plane c,e,s;
 if(!plane(canvas,c)||!plane(effect,e)||!plane(snapshot,s))return false;
 for(unsigned i=0;i<4;i++)if(!isfinite(local[i])||!isfinite(anchor[i]))return false;
 if(local[2]<=0||local[3]<=0||anchor[0]<=0||anchor[1]<=0)return false;
 const float det=e.xx*e.yy-e.xy*e.yx;
 const float ix=e.yy/det,iy=-e.xy/det,jx=-e.yx/det,jy=e.xx/det;
 const float a=ix*s.xx+iy*s.yx,b=ix*s.xy+iy*s.yy;
 const float d=jx*s.xx+jy*s.yx,f=jx*s.xy+jy*s.yy;
 const float tx=ix*(s.x-e.x)+iy*(s.y-e.y),ty=jx*(s.x-e.x)+jy*(s.y-e.y);
 out={{local[2],local[3]},{tx-local[0],ty-local[1]},{a,d,b,f},
      {(c.xx*tx+c.xy*ty+c.x)*anchor[0]+anchor[2],(c.yx*tx+c.yy*ty+c.y)*anchor[1]+anchor[3]},
      {(c.xx*a+c.xy*d)*anchor[0],(c.yx*a+c.yy*d)*anchor[1],
       (c.xx*b+c.xy*f)*anchor[0],(c.yx*b+c.yy*f)*anchor[1]},
      1.f/fmaxf(hypotf(a,b),hypotf(d,f))};
 if(!isfinite(out.scale)||out.scale<.0001f||out.scale>10000.f)return false;
 for(float v:out.textureToLocal)if(!isfinite(v))return false;
 for(float v:out.textureToDesktop)if(!isfinite(v))return false;
 return isfinite(out.localOffset[0])&&isfinite(out.localOffset[1])&&
        isfinite(out.desktopOrigin[0])&&isfinite(out.desktopOrigin[1]);
}
}
