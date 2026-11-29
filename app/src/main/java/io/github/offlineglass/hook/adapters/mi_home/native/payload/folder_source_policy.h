#pragma once
namespace home_folder_source {
// Verified folder surfaces keep the SAME native scene input during ordinary
// paint, drag, open/close overlay and final rebinding. Transparent parts resolve
// over live wallpaper; icons/widgets/other folders already below remain present.
// Dock/search continue to use their separately accepted source contracts.
inline bool full_scene(bool dock,bool search,bool /*interaction*/){return !dock&&!search;}
}
