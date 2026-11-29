// Native protocol contract checks: layout roles, ambiguity and graph rebinding.
#include "semantic_contract.h"
#include <vector>
#include <cstdio>
#include <cstdlib>
using namespace home_semantics;
using Bytes=std::vector<unsigned char>;
template<class T> static void put(Bytes& bytes,T value){
 const auto* p=reinterpret_cast<const unsigned char*>(&value);bytes.insert(bytes.end(),p,p+sizeof(value));
}
static void node(Bytes& bytes,int id,int role,float x,float y,float width,float height,
                 std::vector<int> children={},float scroll=0){
 put<int32_t>(bytes,id);put<uint64_t>(bytes,0);put<uint32_t>(bytes,0);
 for(int i=0;i<7;i++)put<int32_t>(bytes,-1);
 for(int i=0;i<3;i++)put<float>(bytes,0);
 put<int32_t>(bytes,role);
 for(int i=0;i<5;i++){put<int32_t>(bytes,-1);put<int32_t>(bytes,-1);}
 for(int i=0;i<3;i++)put<int32_t>(bytes,-1);
 put<int32_t>(bytes,0);put<int32_t>(bytes,0);
 for(float f:{0.f,0.f,width,height})put<float>(bytes,f);
 float matrix[16]{};for(int i=0;i<4;i++)matrix[i*5]=1;
 matrix[12]=x+scroll;matrix[13]=y;
 for(float f:matrix)put<float>(bytes,f);
 put<uint32_t>(bytes,children.size());
 for(int repeat=0;repeat<2;repeat++)for(int child:children)put<int32_t>(bytes,child);
 put<uint32_t>(bytes,0);
}
static void require(bool valid,const char* message){if(!valid){std::fprintf(stderr,"FAIL: %s\n",message);std::exit(1);}}
static StringView strings[]={{"com.miui.home:id/hotseat",24},{"com.miui.home:id/folder",23},{"obfuscated-unrelated-name",25}};
static void string_lengths(){for(auto& s:strings)s.size=strlen(s.data);}
static Bytes graph(int first=10,float density=1,float vw=1080,float vh=2400){
 Bytes bytes;std::vector<int> ids;for(int i=0;i<7;i++)ids.push_back(first+i);
 node(bytes,0,-1,0,0,vw,vh,{1,2});node(bytes,1,-1,0,0,vw,vh,ids);
 node(bytes,2,0,0,2082*density,vw,256*density);
 // Source layouts: 1x1, 1x2, 2x1, both 2x2 previews, both 4x2 previews.
 const int widths[]={254,254,508,508,508,1016,1016};
 const int heights[]={256,512,256,512,512,512,512};
 for(int i=0;i<7;i++)node(bytes,first+i,1,(32+i*1100)*density,151*density,widths[i]*density,heights[i]*density);
 return bytes;
}
static bool update(Model& model,const Bytes& bytes,Snapshot& snapshot){return model.update(bytes.data(),bytes.size(),strings,3,snapshot);}
int main(){
 string_lengths();static Model model;Snapshot snapshot{};
 require(update(model,graph(),snapshot),"complete graph");require(snapshot.count==7,"all seven layout owners");
 require(snapshot.viewport[0]==1080&&snapshot.viewport[1]==2400,"native viewport");
 // Source names unrelated to resource roles may change without breaking binding.
 strings[2]={"renamed-another-internal-symbol",31};strings[2].size=strlen(strings[2].data);
 require(update(model,graph(),snapshot)&&snapshot.count==7,"unrelated symbol rename");
 uint64_t old_epoch=snapshot.epoch;Bytes duplicate;node(duplicate,1,-1,0,0,1080,2400);node(duplicate,1,-1,0,0,1080,2400);
 require(!update(model,duplicate,snapshot)&&snapshot.epoch==old_epoch,"duplicate identity rejected without replacing published snapshot");
 Bytes ambiguous;node(ambiguous,0,-1,0,0,1080,2400,{1,2,3});node(ambiguous,3,0,0,2082,1080,256);
 require(!update(model,ambiguous,snapshot),"ambiguous hotseat rejected");
 require(update(model,graph(),snapshot),"recovery after ambiguity");
 Bytes motion;std::vector<int> ids;for(int i=0;i<7;i++)ids.push_back(10+i);
 node(motion,1,-1,0,0,1080,2400,ids,-1080);
 require(update(model,motion,snapshot),"incremental parent transform");
 require(snapshot.count==7&&snapshot.folders[0].bounds[0]==32-1080,"offscreen owners follow actual parent motion");
 require(update(model,graph(110),snapshot),"tree reconstruction");
 require(snapshot.count==7&&snapshot.folders[0].id==110,"old detached owners invalidated and new owners bound");
 for(auto viewport:std::vector<std::pair<float,float>>{{1220,2712},{1440,3200}}){
  require(update(model,graph(110,viewport.first/1080,viewport.first,viewport.second),snapshot),"higher-resolution geometry");
  require(snapshot.viewport[0]==viewport.first&&snapshot.viewport[1]==viewport.second&&snapshot.count==7,"viewport does not use a fixed resolution");
 }
 std::puts("PASS: seven layouts, semantic rename, identity rejection, ambiguity recovery, motion, reconstruction, 1.5K/2K geometry");
 return 0;
}
