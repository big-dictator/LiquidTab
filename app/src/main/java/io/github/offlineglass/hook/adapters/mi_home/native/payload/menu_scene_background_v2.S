.text
.global menu_scene_params_hook
.hidden menu_scene_params_hook
.type menu_scene_params_hook,%function
menu_scene_params_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 adrp x9,menu_scene_default
 str d0,[x9,:lo12:menu_scene_default]
 adrp x9,menu_scene_samples
 ldr x10,[x9,:lo12:menu_scene_samples]
 add x10,x10,#1
 str x10,[x9,:lo12:menu_scene_samples]
 adrp x9,menu_scene_valid
 ldr x10,[x9,:lo12:menu_scene_valid]
 cbz x10,1f
 adrp x9,menu_scene_config
 ldr d0,[x9,:lo12:menu_scene_config]
1:
 ldp x9,x10,[sp]
 add sp,sp,#32
 adrp x17,menu_scene_params_resume
 ldr x17,[x17,:lo12:menu_scene_params_resume]
 br x17
.global menu_scene_observe_hook
.hidden menu_scene_observe_hook
.type menu_scene_observe_hook,%function
menu_scene_observe_hook:
 str x9,[sp,#-16]!
 adrp x9,menu_scene_actual
 str d0,[x9,:lo12:menu_scene_actual]
 ldr x9,[sp],#16
 adrp x17,menu_scene_observe_resume
 ldr x17,[x17,:lo12:menu_scene_observe_resume]
 br x17
.section .note.GNU-stack,"",%progbits
