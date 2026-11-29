.text
.hidden mi_home_shell_owner
.hidden mi_home_shell_ambiguous
.global mi_home_shell_hook
.hidden mi_home_shell_hook
.hidden mi_home_shell_original
.type mi_home_shell_hook,%function
mi_home_shell_hook:
 sub sp,sp,#48
 stp x9,x10,[sp]
 stp x11,x12,[sp,#16]
 mrs x9,nzcv
 str x9,[sp,#32]
 sub x11,x0,#0
 adrp x9,mi_home_shell_owner
 add x9,x9,:lo12:mi_home_shell_owner
 ldar x10,[x9]
 cbz x10,1f
 cmp x10,x11
 b.eq 2f
 adrp x9,mi_home_shell_ambiguous
 mov x10,#1
 str x10,[x9,:lo12:mi_home_shell_ambiguous]
 b 2f
1: stlr x11,[x9]
2: ldr x9,[sp,#32]
 msr nzcv,x9
 ldp x9,x10,[sp]
 ldp x11,x12,[sp,#16]
 add sp,sp,#48
 adrp x17,mi_home_shell_original
 ldr x17,[x17,:lo12:mi_home_shell_original]
 br x17
.size mi_home_shell_hook,.-mi_home_shell_hook
.global mi_home_shell_thunk_hook
.hidden mi_home_shell_thunk_hook
.hidden mi_home_shell_thunk_original
.type mi_home_shell_thunk_hook,%function
mi_home_shell_thunk_hook:
 sub sp,sp,#48
 stp x9,x10,[sp]
 stp x11,x12,[sp,#16]
 mrs x9,nzcv
 str x9,[sp,#32]
 sub x11,x0,#8
 adrp x9,mi_home_shell_owner
 add x9,x9,:lo12:mi_home_shell_owner
 ldar x10,[x9]
 cbz x10,1f
 cmp x10,x11
 b.eq 2f
 adrp x9,mi_home_shell_ambiguous
 mov x10,#1
 str x10,[x9,:lo12:mi_home_shell_ambiguous]
 b 2f
1: stlr x11,[x9]
2: ldr x9,[sp,#32]
 msr nzcv,x9
 ldp x9,x10,[sp]
 ldp x11,x12,[sp,#16]
 add sp,sp,#48
 adrp x17,mi_home_shell_thunk_original
 ldr x17,[x17,:lo12:mi_home_shell_thunk_original]
 br x17
.size mi_home_shell_thunk_hook,.-mi_home_shell_thunk_hook
.section .note.GNU-stack,"",%progbits
