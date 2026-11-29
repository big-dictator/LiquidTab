#pragma once
#include <dlfcn.h>
#include <stdio.h>
#include <string.h>
// Resolve siblings from THIS immutable module payload, whether loaded from a
// target-private generation directory or an APK. No device installation path.
__attribute__((noinline)) static const char* home_runtime_path(const char*leaf){
 static thread_local char path[4096];Dl_info info{};
 if(!leaf||strchr(leaf,'/')||!dladdr(reinterpret_cast<void*>(home_runtime_path),&info)||!info.dli_fname)return nullptr;
 const char*slash=strrchr(info.dli_fname,'/');if(!slash)return nullptr;
 size_t prefix=slash-info.dli_fname+1,n=strlen(leaf);if(prefix+n>=sizeof(path))return nullptr;
 memcpy(path,info.dli_fname,prefix);memcpy(path+prefix,leaf,n+1);return path;
}
