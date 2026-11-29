#pragma once
#include <android/binder_ibinder.h>
#include <android/binder_parcel.h>
#include <android/binder_status.h>
// Android's native PackageManager AIDL has exposed getNamesForUids as its first
// transaction since introduction. Associate the descriptor before a read-only
// query; reject missing service, interface mismatch, unknown or shared UID.
static bool home_package_uid(unsigned uid,const char*expected){
 auto*lib=dlopen("libbinder_ndk.so",RTLD_NOW|RTLD_LOCAL);
 auto check=lib?reinterpret_cast<AIBinder*(*)(const char*)>(dlsym(lib,"AServiceManager_checkService")):nullptr;
 if(!check)return false;AIBinder*service=check("package_native");if(!service)return false;
 static AIBinder_Class*type=AIBinder_Class_define("android.content.pm.IPackageManagerNative",[](void*)->void*{return nullptr;},[](void*){},[](AIBinder*,transaction_code_t,const AParcel*,AParcel*)->binder_status_t{return STATUS_UNKNOWN_TRANSACTION;});
 AParcel*request=nullptr,*reply=nullptr;AStatus*status=nullptr;char name[256]{};int32_t count=0;
 bool ok=AIBinder_associateClass(service,type)&&AIBinder_prepareTransaction(service,&request)==STATUS_OK&&
  AParcel_writeInt32(request,1)==STATUS_OK&&AParcel_writeInt32(request,uid)==STATUS_OK&&
  AIBinder_transact(service,FIRST_CALL_TRANSACTION,&request,&reply,0)==STATUS_OK&&
  AParcel_readStatusHeader(reply,&status)==STATUS_OK&&AStatus_isOk(status)&&
  AParcel_readInt32(reply,&count)==STATUS_OK&&count==1&&
  AParcel_readString(reply,name,[](void*buffer,int32_t n,char**out)->bool{if(n<=0||n>256)return false;*out=static_cast<char*>(buffer);return true;})==STATUS_OK&&
  !strcmp(name,expected);
 if(request)AParcel_delete(request);if(reply)AParcel_delete(reply);if(status)AStatus_delete(status);AIBinder_decStrong(service);return ok;
}
