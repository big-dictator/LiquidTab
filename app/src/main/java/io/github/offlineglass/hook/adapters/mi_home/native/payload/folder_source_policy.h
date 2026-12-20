#pragma once
namespace home_folder_source {
// Verified folder surfaces keep the SAME native scene input during ordinary
// paint, drag, open/close overlay and final rebinding. Transparent parts resolve
// over live wallpaper; icons/widgets/other folders already below remain present.
// Search and engines without verified snapshot transforms retain their
// wallpaper-only path. A mapped Dock keeps the same scene across handoff.
inline bool full_scene(bool dock,bool search,bool /*interaction*/,bool mapped_dock=false){
 return !search&&(!dock||mapped_dock);
}
}
