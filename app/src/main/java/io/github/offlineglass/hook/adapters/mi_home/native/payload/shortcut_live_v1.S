.text
.global menu_scene_params_hook
.hidden menu_scene_params_hook
.type menu_scene_params_hook,%function
menu_scene_params_hook:
 add x0,x22,#0x30
 str x9,[sp,#-16]!
 adrp x9,menu_scene_samples
 ldr x17,[x9,:lo12:menu_scene_samples]
 add x17,x17,#1
 str x17,[x9,:lo12:menu_scene_samples]
 ldr x9,[sp],#16
 adrp x17,menu_scene_params_resume
 ldr x17,[x17,:lo12:menu_scene_params_resume]
 br x17
.global menu_scene_observe_hook
.hidden menu_scene_observe_hook
menu_scene_observe_hook:
 ret
.section .note.GNU-stack,"",%progbits
