.equ DOCK_STACK_TAG,0x1e8f21c
.equ DOCK_GLASS_TAG,0x20b631c
.macro DOCK_GLASS_POOL
 .inst 0x91439361
 .inst 0xf944e021
.endm
