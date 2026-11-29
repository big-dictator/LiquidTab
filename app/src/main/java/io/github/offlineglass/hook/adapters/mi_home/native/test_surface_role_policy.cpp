#include "payload/surface_role_policy.h"
#include <cassert>
int main(){
 using namespace home_surface_role;
 assert(ancestor(8,false)==8);
 assert(ancestor(1|8,false)==1);
 assert(ancestor(2|8,false)==2);
 assert(ancestor(1|2,false)==0);
 assert(ancestor(1|8,true)==4);
 assert(ancestor(kLargeFolder|4,true,kLargeFolder)==kLargeFolder);
 assert(ancestor(1|4,true,1)==1);
 assert(ancestor(kLargeFolder|4,true)==4);
 assert(resolved(1,8)==1&&resolved(2,8)==2&&resolved(4,8)==4);
 assert(resolved(8,1)==8);
 assert(resolved(1|8,1)==0);
 assert(resolved(0,1|8)==0);
 assert(resolved(0,8)==8);
 assert(ancestor(16,false)==16);
 assert(ancestor(16,true)==4);
 assert(ancestor(8|16,false)==0);
 assert(resolved(16,1)==16);
 assert(resolved(0,16)==16);
 assert(resolved(16|1,16)==0);
 assert(resolved(0,16|1)==0);
 assert(folder_preview_allowed(0));
 assert(folder_preview_allowed(1|kLargeFolder|4));
 assert(!folder_preview_allowed(8));
 assert(!folder_preview_allowed(2));
 assert(!folder_preview_allowed(16|kLargeFolder));
 assert(!folder_preview_allowed(kSquareWidget));
}
