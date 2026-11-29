#include <stdio.h>
#include <stdlib.h>
#include "payload/menu_opacity_policy.h"
static void require(bool v,const char*s){if(!v){fprintf(stderr,"FAIL %s\n",s);exit(1);}}
int main(){
 uintptr_t out=0,nil=0x10001;
 require(home_menu_opacity::route(true,nil,nil+48,out)&&out==nil+32,"liquid menu requests stable native opacity distribution");
 require(home_menu_opacity::route(false,nil,nil+48,out)&&out==nil+48,"native material routing preserved");
 require(home_menu_opacity::route(false,nil,nil+32,out)&&out==nil+32,"existing native true retained");
 require(home_menu_opacity::route(true,nil,nil+32,out)&&out==nil+32,"repeated enable is stable");
 require(!home_menu_opacity::route(true,nil,0x777,out)&&out==0x777,"invalid ABI value rejected unchanged");
 puts("PASS opacity routing modes, repeat and invalid value");
}
