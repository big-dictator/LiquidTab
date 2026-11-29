#include "protected_code_pages.h"
#include <vector>
#include <cstdio>
#include <cstdlib>
using namespace home_code_pages;
static void check(bool value,const char* why){if(!value){std::fprintf(stderr,"FAIL: %s\n",why);std::exit(1);}}
int main(){
 Ranges pages;check(pages.add_page(0x4123,0x1000),"first native entry");
 check(pages.add_page(0x2123,0x1000)&&pages.add_page(0x5123,0x1000),"unsorted entries");
 check(pages.add_page(0x4abc,0x1000)&&pages.count()==2&&pages.bytes()==0x3000,"merge duplicate and adjacent pages");
 std::vector<Range> gaps;size_t pinned=0;
 auto record=[&](uintptr_t p,size_t n){gaps.push_back({p,p+n});return true;};
 check(pages.apply(0x1000,0x6000,record,pinned),"split reclaim succeeds");
 check(pinned==0x3000&&gaps.size()==3,"exclude exactly owned pages");
 check(gaps[0].start==0x1000&&gaps[0].end==0x2000&&gaps[1].start==0x3000&&gaps[1].end==0x4000&&gaps[2].start==0x6000&&gaps[2].end==0x7000,"native gaps preserve order and boundaries");
 Ranges original_pin;original_pin.add_page(0x1123,0x1000);size_t released=0;
 check(pages.apply(0x1000,0x6000,[&](uintptr_t p,size_t n){size_t existing=0;return original_pin.apply(p,n,[&](uintptr_t,size_t bytes){released+=bytes;return true;},existing);},pinned),"existing native pin is still applied");
 check(released==0x2000&&pinned==0x3000,"native freed-byte count excludes both sets of protected pages");
 unsigned calls=0;
 check(!pages.apply(0x1000,0x6000,[&](uintptr_t p,size_t){++calls;return p!=0x3000;},pinned)&&calls==2,"native reclaim failure propagated without continuing");
 gaps.clear();check(pages.apply(0x2100,0x100,record,pinned)&&gaps.empty()&&pinned==0x100,"fully protected subrange");
 gaps.clear();check(pages.apply(0x8000,0x1000,record,pinned)&&gaps.size()==1&&pinned==0,"unrelated mappings preserved");
 calls=0;check(!pages.apply(UINTPTR_MAX-8,16,[&](uintptr_t,size_t){++calls;return true;},pinned)&&calls==0,"overflow rejected");
 check(!pages.add_page(1,3),"invalid page size rejected");
 Ranges expanded;for(unsigned i=0;i<40;i++)check(expanded.add_page(0x1000+uintptr_t(i)*0x3000,0x1000),"all menu/quality/native hook pages fit beyond legacy 32");check(expanded.count()==40,"separated page identity retained");size_t exact=0;unsigned gap_count=0;check(expanded.apply(0x1000,40*0x3000,[&](uintptr_t,size_t){++gap_count;return true;},exact)&&exact==40*0x1000&&gap_count==40,"expanded bounds protect exactly owned pages");
 for(size_t page:{0x1000,0x4000}){
  Ranges live;
  uintptr_t sites[64];
  for(unsigned i=0;i<64;++i)sites[i]=(4+2*i)*page+4;
  for(unsigned i=0;i<48;++i)check(live.add_page((256+2*i)*page,page),"static renderer pages");
  check(live.add_pages(sites,64,page)&&live.count()==112,"register all dynamic height pages before patching");
  for(unsigned pass=0;pass<10;++pass){
   size_t retained=0;
   check(live.apply(3*page,129*page,[&](uintptr_t start,size_t length){
    for(auto site:sites)check(site<start||site>=start+length,"native reclaim cannot restore a patched word");
    return true;
   },retained)&&retained==64*page,"preserve height hooks after repeated cold reclaim");
  }
  const uintptr_t invalid[]={512*page,0};
  check(!live.add_pages(invalid,2,page)&&live.count()==112,"failed registration leaves the existing guard intact");
 }
 std::puts("PASS: page identity, merging, exact exclusions, original pins, byte accounting, native errors, unrelated mappings, overflow");
}
