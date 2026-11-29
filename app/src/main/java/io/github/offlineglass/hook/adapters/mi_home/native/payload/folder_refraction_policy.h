#pragma once
namespace home_folder_refraction {
// Material ownership comes from the existing native role/semantic contract.
// Dock/search/menus never inherit a folder-only setting, including at zero.
inline float amount(float native_amount,bool dock,bool search,bool menu,unsigned percent){
 if(dock||search||menu)return native_amount;
 return native_amount*(percent>300?300:percent)/100.f;
}
}
