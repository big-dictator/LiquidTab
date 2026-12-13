// Preserve the managed frame and arguments at the layout inflation entry.
.text
.global mi_home_widget_startup_hook
.hidden mi_home_widget_startup_hook
.hidden mi_home_widget_startup_pending
.hidden mi_home_widget_startup_original
.hidden mi_home_await_widget_startup
.type mi_home_widget_startup_hook,%function
mi_home_widget_startup_hook:
 adrp x16,mi_home_widget_startup_pending
 add x16,x16,:lo12:mi_home_widget_startup_pending
 ldar w16,[x16]
 cbz w16,1f
 sub sp,sp,#672
 .irp r,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15
 str x\r,[sp,#(8*\r)]
 .endr
 stp x18,x30,[sp,#128]
 mrs x16,nzcv
 str x16,[sp,#144]
 .irp r,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31
 str q\r,[sp,#(160+16*\r)]
 .endr
 bl mi_home_await_widget_startup
 .irp r,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31
 ldr q\r,[sp,#(160+16*\r)]
 .endr
 ldr x16,[sp,#144]
 msr nzcv,x16
 ldp x18,x30,[sp,#128]
 .irp r,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15
 ldr x\r,[sp,#(8*\r)]
 .endr
 add sp,sp,#672
1:
 adrp x16,mi_home_widget_startup_original
 ldr x16,[x16,:lo12:mi_home_widget_startup_original]
 br x16
.size mi_home_widget_startup_hook,.-mi_home_widget_startup_hook
