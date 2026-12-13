#pragma once
#include "widget_filter_space.h"
namespace home_folder_filter_space {
struct Mapping{float lens[2],offset[2],desktop[4],axis[2];};
inline bool axis(const float*m){
 for(unsigned i=0;i<16;i++)if(!isfinite(m[i]))return false;
 // The native 2D plane has z=0: independent Z scale/translation do not change
 // XY coverage. Reject actual XY shear/rotation/perspective, not an irrelevant
 // depth component animated by the native launcher.
 return m[0]>0&&m[5]>0&&fabsf(m[1])<.0001f&&fabsf(m[4])<.0001f&&fabsf(m[3])<.0001f&&fabsf(m[7])<.0001f&&fabsf(m[15]-1)<.0001f;
}
// Native FolderAnimController scales X and Y independently while shrinking its
// background. Keep native timing/opacity/geometry; convert BOTH axes of its
// actual input, without replacing the trajectory or waiting for a square frame.
inline bool resolve(const float*local,const float*canvas,const float*effect,
                    const float*snapshot,Mapping&out){
 if(!axis(canvas)||!axis(effect)||!axis(snapshot))return false;
 for(unsigned i=0;i<4;i++)if(!isfinite(local[i]))return false;
 if(local[2]<=0||local[3]<=0)return false;
 for(unsigned a=0;a<2;a++){
  unsigned d=a?5:0,t=a?13:12;float scale=effect[d]/snapshot[d];
  out.axis[a]=scale;out.lens[a]=local[a+2]*scale;
  // Local Glass XY belongs to the PARENT container; EffectTransform already
  // belongs to the glass layer itself. Normalize the filter origin to zero
  // and compose the parent inset into desktop placement exactly once.
  float desktop_origin=canvas[t]+canvas[d]*local[a];
  out.offset[a]=-(effect[t]-snapshot[t])/snapshot[d];
  out.desktop[a]=canvas[d]*snapshot[d]/effect[d];
  out.desktop[a+2]=desktop_origin+canvas[d]*(snapshot[t]-effect[t])/effect[d];
  float prefix=fminf(desktop_origin,0.f)*effect[d]/(canvas[d]*snapshot[d]);
  out.offset[a]-=prefix;out.desktop[a+2]-=prefix*out.desktop[a];
 }
 return true;
}

// The launcher animates the z=0 page plane with a Flutter Matrix4. Retain
// its homogeneous row: rotation around X/Y can change W across one folder.
struct Homography {
 double row[3][3];
};
inline Homography page_plane(const float* matrix){
 return {{{matrix[0],matrix[4],matrix[12]},
          {matrix[1],matrix[5],matrix[13]},
          {matrix[3],matrix[7],matrix[15]}}};
}
inline bool needs_projection(const float* matrix){
 return fabsf(matrix[1])>.001f||fabsf(matrix[4])>.001f||
        matrix[0]<=0||matrix[5]<=0||
        fabsf(matrix[3])>1e-7f||fabsf(matrix[7])>1e-7f||fabsf(matrix[15]-1.f)>.0001f;
}
inline Homography compose(const Homography& outer,const Homography& inner){
 Homography result{};
 for(unsigned y=0;y<3;y++)for(unsigned x=0;x<3;x++)
  for(unsigned k=0;k<3;k++)result.row[y][x]+=outer.row[y][k]*inner.row[k][x];
 return result;
}
inline bool invert(const Homography& matrix,Homography& inverse){
 const auto& m=matrix.row;
 Homography adjugate{{
  {m[1][1]*m[2][2]-m[1][2]*m[2][1],m[0][2]*m[2][1]-m[0][1]*m[2][2],m[0][1]*m[1][2]-m[0][2]*m[1][1]},
  {m[1][2]*m[2][0]-m[1][0]*m[2][2],m[0][0]*m[2][2]-m[0][2]*m[2][0],m[0][2]*m[1][0]-m[0][0]*m[1][2]},
  {m[1][0]*m[2][1]-m[1][1]*m[2][0],m[0][1]*m[2][0]-m[0][0]*m[2][1],m[0][0]*m[1][1]-m[0][1]*m[1][0]},
 }};
 const double determinant=m[0][0]*adjugate.row[0][0]+m[0][1]*adjugate.row[1][0]+m[0][2]*adjugate.row[2][0];
 if(!isfinite(determinant)||fabs(determinant)<1e-12)return false;
 for(auto& row:adjugate.row)for(double& value:row)value/=determinant;
 inverse=adjugate;
 return true;
}
inline double dot(const double (&row)[3],double x,double y){
 return row[0]*x+row[1]*y+row[2];
}
inline bool project(const Homography& matrix,double x,double y,double& px,double& py){
 const double w=dot(matrix.row[2],x,y);
 if(!isfinite(w)||w<=1e-6)return false;
 px=dot(matrix.row[0],x,y)/w;
 py=dot(matrix.row[1],x,y)/w;
 return isfinite(px)&&isfinite(py)&&fabs(px)<1e7&&fabs(py)<1e7;
}
struct ProjectedFrame {float x,y,width,height,scale;};
inline bool frame(const float* matrix,float left,float top,float right,float bottom,ProjectedFrame& out){
 if(!(right>left&&bottom>top))return false;
 const auto plane=page_plane(matrix);
 double lo_x=1e7,lo_y=1e7,hi_x=-1e7,hi_y=-1e7;
 for(float y:{top,bottom})for(float x:{left,right}){
  double px,py;if(!project(plane,x,y,px,py))return false;
  lo_x=fmin(lo_x,px);lo_y=fmin(lo_y,py);hi_x=fmax(hi_x,px);hi_y=fmax(hi_y,py);
 }
 // Keep the lens's local radius independent of its screen AABB. Use the
 // tangent through the center, including the division by the changing W.
 const double x=(double(left)+right)*.5,y=(double(top)+bottom)*.5;
 double px,py;if(!project(plane,x,y,px,py))return false;
 const double w=dot(plane.row[2],x,y);
 const double dx=(plane.row[0][0]-px*plane.row[2][0])/w,dy=(plane.row[1][0]-py*plane.row[2][0])/w;
 const double ex=(plane.row[0][1]-px*plane.row[2][1])/w,ey=(plane.row[1][1]-py*plane.row[2][1])/w;
 const double scale=hypot(dx,dy);
 if(scale<=1e-5||fabs(dx*ey-dy*ex)<1e-8||hi_x<=lo_x||hi_y<=lo_y)return false;
 out={float((hi_x+lo_x)*.5),float((hi_y+lo_y)*.5),float(hi_x-lo_x),float(hi_y-lo_y),float(scale)};
 return true;
}
struct Projection {
 float basis[4],origin[2],weight[3];
};
struct ProjectedMapping {
 Projection local,desktop;
 float scale;
};
inline Projection pack(const Homography& matrix,double normalizer){
 const auto& m=matrix.row;
 return {{float(m[0][0]/normalizer),float(m[1][0]/normalizer),
          float(m[0][1]/normalizer),float(m[1][1]/normalizer)},
         {float(m[0][2]/normalizer),float(m[1][2]/normalizer)},
         {float(m[2][0]/normalizer),float(m[2][1]/normalizer),float(m[2][2]/normalizer)}};
}
inline bool valid(const Projection& projection){
 for(float f:projection.basis)if(!isfinite(f))return false;
 for(float f:projection.origin)if(!isfinite(f))return false;
 for(float f:projection.weight)if(!isfinite(f))return false;
 return true;
}
// Native filter-space matrices describe local -> pass and texel -> pass.
// Match both to the desktop canvas through their common z=0 plane.
inline bool resolve_projected(const float* local,const float* canvas,const float* effect,
                              const float* snapshot,const float (&crop)[2],ProjectedMapping& out,
                              const float* widget_anchor=nullptr){
 for(unsigned i=0;i<4;i++)if(!isfinite(local[i]))return false;
 if(local[2]<=0||local[3]<=0)return false;
 const auto effect_plane=page_plane(effect),snapshot_plane=page_plane(snapshot);
 Homography pass_to_local{},filter_to_texture{};
 if(!invert(effect_plane,pass_to_local))return false;
 auto texture_to_filter=compose(pass_to_local,snapshot_plane);
 // As in the axis-aligned folder path, EffectTransform already starts at
 // the glass layer's local origin. The Canvas still includes its parent.
 const Homography parent_offset{{{1,0,local[0]},{0,1,local[1]},{0,0,1}}};
 if(widget_anchor){
  // Widget EffectTransform includes the original filter rectangle origin.
  const Homography zero_origin{{{1,0,-local[0]},{0,1,-local[1]},{0,0,1}}};
  texture_to_filter=compose(zero_origin,texture_to_filter);
 }
 const auto filter_to_desktop=compose(page_plane(canvas),parent_offset);
 auto texture_to_desktop=compose(filter_to_desktop,texture_to_filter);
 if(crop[0]||crop[1]){
  // The existing folder snapshot truncates the leading viewport crop.
  // Apply that displacement in desktop space and inverse-project it so
  // a rotated lens preserves the geometry that's outside the texture.
  const Homography viewport{{{1,0,crop[0]},{0,1,crop[1]},{0,0,1}}};
  Homography desktop_to_filter{};
  if(!invert(filter_to_desktop,desktop_to_filter))return false;
  texture_to_desktop=compose(viewport,texture_to_desktop);
  texture_to_filter=compose(desktop_to_filter,texture_to_desktop);
 }
 if(!invert(texture_to_filter,filter_to_texture))return false;
 if(widget_anchor){
  const Homography anchor{{{widget_anchor[0],0,widget_anchor[2]},
                            {0,widget_anchor[1],widget_anchor[3]},{0,0,1}}};
  texture_to_desktop=compose(anchor,texture_to_desktop);
 }
 double tx,ty;
 const double cx=local[2]*.5,cy=local[3]*.5;
 if(!project(filter_to_texture,cx,cy,tx,ty))return false;
 const double local_w=dot(texture_to_filter.row[2],tx,ty);
 const double desktop_w=dot(texture_to_desktop.row[2],tx,ty);
 if(fabs(local_w)<1e-12||fabs(desktop_w)<1e-12)return false;
 out.local=pack(texture_to_filter,local_w);
 out.desktop=pack(texture_to_desktop,desktop_w);
 if(!valid(out.local)||!valid(out.desktop))return false;
 const auto& m=texture_to_filter.row;
 const double x=hypot(m[0][0]-cx*m[2][0],m[0][1]-cx*m[2][1])/fabs(local_w);
 const double y=hypot(m[1][0]-cy*m[2][0],m[1][1]-cy*m[2][1])/fabs(local_w);
 out.scale=float(1./fmax(x,y));
 return isfinite(out.scale)&&out.scale>=.0001f&&out.scale<=10000.f;
}
}
