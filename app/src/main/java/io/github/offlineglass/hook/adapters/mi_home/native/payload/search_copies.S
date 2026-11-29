.text
.global mi_home_search_copy_hook
.hidden mi_home_search_copy_hook
.hidden mi_home_search_copy_original
.type mi_home_search_copy_hook,%function
mi_home_search_copy_hook:
    // This native method returns shared_ptr through x8; x0 is the source.
    sub sp, sp, #48
    stp x0, x30, [sp]
    str x8, [sp, #16]
    adrp x17, mi_home_search_copy_original
    ldr x17, [x17, :lo12:mi_home_search_copy_original]
    blr x17
    str x0, [sp, #24]
    ldr x0, [sp]
    ldr x1, [sp, #16]
    bl mi_home_search_copy
    ldr x0, [sp, #24]
    ldr x30, [sp, #8]
    add sp, sp, #48
    ret
.size mi_home_search_copy_hook,.-mi_home_search_copy_hook
.section .note.GNU-stack,"",%progbits
