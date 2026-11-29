#pragma once
#include <android/binder_ibinder.h>
#include <stddef.h>
#include <stdint.h>
#include <string>
#include "home_public_api.h"

// Public HYOS C ABI, not the launcher's Rust implementation or object offsets.
// RStr/ROption/RResult are repr(C). Ownership is returned to the exporting ABI.
namespace home_content {
struct Str {const char*data;size_t size;};
struct OptionalStr {uint8_t none;uint8_t padding[7];Str value;};
struct String {void*data;size_t size,capacity;const uintptr_t*vtable;};
struct Error {int32_t code;uint32_t padding;String message;};
struct OptionalBundle {uint8_t none;uint8_t padding[7];void*value;};
struct Result {uint8_t failed;uint8_t padding[7];union {OptionalBundle bundle;Error error;};};
static_assert(sizeof(Str)==16&&sizeof(OptionalStr)==24&&sizeof(String)==32&&sizeof(Error)==40&&sizeof(Result)==48);
static_assert(offsetof(Result,error.message)==16&&offsetof(Result,bundle.value)==16);
struct Api {
 void*(*create)(void**)=nullptr;
 void(*destroy)(void*)=nullptr;
 Result(*call)(void*,Str,Str,const OptionalStr*,void*)=nullptr;
 AIBinder*(*binder)(void*,Str)=nullptr;
 void(*drop)(void*)=nullptr;
 uint64_t attempted_epoch=0;std::string rejection;
 bool load(std::string&why){
  if(create&&destroy&&call&&binder&&drop)return true;
  auto epoch=home_public::loader_epoch.load();
  if(attempted_epoch==epoch){why=rejection;return false;}attempted_epoch=epoch;
  auto rejected=[&](){rejection=why;return false;};
  const char*core="libhyper_os_core_data_public.so",*schema="libhyper_os_schema_public.so";
  create=reinterpret_cast<decltype(create)>(home_public::lookup(core,"content_resolver_new",why));if(!create)return rejected();
  destroy=reinterpret_cast<decltype(destroy)>(home_public::lookup(core,"content_resolver_delete",why));if(!destroy)return rejected();
  call=reinterpret_cast<decltype(call)>(home_public::lookup(core,"content_resolver_operation_call",why));if(!call)return rejected();
  binder=reinterpret_cast<decltype(binder)>(home_public::lookup(schema,"Bundle_get_spibinder",why));if(!binder)return rejected();
  drop=reinterpret_cast<decltype(drop)>(home_public::lookup(schema,"Bundle_drop",why));if(!drop)return rejected();return true;
 }
 AIBinder*acquire(void*runtime,std::string&why){
  if(!runtime){why="native Runtime not ready";return nullptr;}if(!load(why))return nullptr;
  void*resolver=create(&runtime);if(!resolver){why="native ContentResolver unavailable";return nullptr;}
  static constexpr char authority[]="io.github.offlineglass.settings",method[]="home_native_endpoint",key[]="endpoint";
  const OptionalStr none{1,{}, {nullptr,0}};
  auto result=call(resolver,{authority,sizeof(authority)-1},{method,sizeof(method)-1},&none,nullptr);
  destroy(resolver);
  if(result.failed==1){
   auto&s=result.error.message;
   why="ContentResolver error "+std::to_string(result.error.code);
   if(s.data&&s.size<=2048)why+=": "+std::string(static_cast<char*>(s.data),s.size);
   // abi_stable RVec<u8> prefix: metadata (accessibility, layout), type_id,
   // destructor. Invoke the producer's destructor, never free Rust memory here.
   if(s.vtable&&(s.vtable[0]&2)&&s.vtable[3])reinterpret_cast<void(*)(String*)>(s.vtable[3])(&s);
   return nullptr;
  }
  if(result.failed!=0||result.bundle.none>1){why="ContentResolver result ABI rejected";return nullptr;}
  if(result.bundle.none||!result.bundle.value){why="module returned no settings endpoint";return nullptr;}
  auto*endpoint=binder(result.bundle.value,{key,sizeof(key)-1});drop(result.bundle.value);
  if(!endpoint)why="module Binder endpoint missing";
  return endpoint; // owned AIBinder*, independent of the now-dropped Bundle
 }
};
}
