#include "payload/dock_callback_allocation.h"
#include <cassert>
template<class T>T read(const unsigned char* p){T value;memcpy(&value,p,sizeof(value));return value;}
int main(){
 alignas(16) unsigned char memory[160];memset(memory,0xA5,sizeof(memory));
 uintptr_t begin=reinterpret_cast<uintptr_t>(memory),top=begin;
 home_dock_callback::Values v{0x1d01c,0x3935c,0x10001,0x20001,0x30001,0x40001,0x12345678};
 assert(!home_dock_callback::allocate(&top,begin+80,v));assert(top==begin);
 for(auto byte:memory)assert(byte==0xA5);
 auto callback=home_dock_callback::allocate(&top,begin+sizeof(memory),v);
 assert(callback==begin+33&&top==begin+80);
 assert(read<uint64_t>(memory)==0x1d21c&&read<uint32_t>(memory+8)==2);
 assert(read<uint32_t>(memory+12)==uint32_t(v.nil));
 assert(read<uint32_t>(memory+16)==v.controller&&read<uint32_t>(memory+20)==v.grid);
 assert(read<uint64_t>(memory+32)==v.closure_tag&&read<uint32_t>(memory+52)==v.function);
 assert(read<uint32_t>(memory+56)==uint32_t(begin+1)&&read<uint64_t>(memory+64)==v.entry);
 for(unsigned i=80;i<sizeof(memory);i++)assert(memory[i]==0xA5);
 top=begin+1;assert(!home_dock_callback::allocate(&top,begin+sizeof(memory),v));assert(top==begin+1);
 top=begin+8;assert(home_dock_callback::allocate(&top,begin+sizeof(memory),v)==begin+41);
 assert(top==begin+88);
}
