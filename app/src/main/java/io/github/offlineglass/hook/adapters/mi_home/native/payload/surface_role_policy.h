#pragma once
namespace home_surface_role {
constexpr unsigned kLargeFolder=32;
constexpr unsigned kSquareWidget=64;
constexpr unsigned kClockWidget=128;
constexpr unsigned kSquareClockWidget=kSquareWidget|kClockWidget;
constexpr unsigned kWidgetRoles=16|kSquareWidget|kClockWidget;
inline bool folder(unsigned role){return role==1||role==kLargeFolder;}
inline bool widget(unsigned role){return role==16||role==kSquareWidget||role==kClockWidget||role==kSquareClockWidget;}
inline unsigned unique(unsigned role){
 if(role==(1|kLargeFolder))return 1; // Identity still proves a folder, size is ambiguous.
 if(role==(16|kSquareWidget))return 16;
 return folder(role)||role==2||role==4||role==8||widget(role)?role:0;
}
inline unsigned ancestor(unsigned roles,bool menu,unsigned inner_folder=0){
 if(menu&&folder(unique(inner_folder)))return unique(inner_folder);
 if(menu)return 4;
 unsigned primary=roles&(3|kLargeFolder);
 if(primary)return unique(primary);
 if(roles==(16|kSquareWidget))return kSquareWidget;
 if((roles&kClockWidget)&&!(roles&~(kWidgetRoles|4u)))return roles&kSquareClockWidget;
 return unique(roles&~4u);
}
// Exact retained native-object ownership outranks value-equal filter aliases.
// Ambiguous exact ownership must not fall through to a weaker match.
inline unsigned resolved(unsigned exact,unsigned equivalent){return exact?unique(exact):unique(equivalent);}
inline bool folder_preview_allowed(unsigned exact){
 // A captured folder clip already proves the source. Only conflicting exact
 // ownership can veto it. A shortcut-scoped filter can belong to this copy.
 return !(exact&~(1u|4u|kLargeFolder));
}
}
