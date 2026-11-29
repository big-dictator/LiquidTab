#include <cassert>
#include <utility>
#include "payload/engine_shared_pair.h"

using namespace home_engine_shared;
static uint64_t a[2]{},b[2]{};
static unsigned released;

static void release_owner(void* control) {
 assert(control==a||control==b);
 auto& owners_minus_one=static_cast<uint64_t*>(control)[1];
 if(owners_minus_one--==0)++released;
}

int main() {
 int first=0,second=0;
 Pair source{&first,a},backdrop{},descriptor{};
 assert(replace(backdrop,source,release_owner));
 Pair donor=backdrop;
 retain(donor);
 // The native Make call moves its argument into a texture input.
 Pair input=std::exchange(donor,Pair{});
 release(donor,release_owner);
 assert(replace(descriptor,backdrop,release_owner));
 for(unsigned i=0;i<1000;++i)
  assert(!replace(descriptor,backdrop,release_owner));
 assert(a[1]==3&&released==0);

 release(source,release_owner);
 // Matching object addresses do not imply matching ownership.
 source={&first,b};
 assert(replace(backdrop,source,release_owner));
 assert(replace(descriptor,backdrop,release_owner));
 assert(released==0&&a[1]==0);
 assert(replace(input,backdrop,release_owner));
 assert(released==1&&b[1]==3);
 // Aliasing the same owner only changes the object pointer.
 assert(replace(input,{&second,b},release_owner));
 assert(input.object==&second&&b[1]==3);
 release(source,release_owner);
 release(descriptor,release_owner);
 release(backdrop,release_owner);
 release(input,release_owner);
 release(input,release_owner);
 assert(!input.object&&!input.control&&released==2);
}
