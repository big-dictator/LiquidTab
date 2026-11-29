.text
.global mi_home_search_owner_hook
.hidden mi_home_search_owner_hook
.hidden mi_home_search_owner_original
.hidden mi_home_search_queue
.hidden mi_home_search_stats
.hidden mi_home_search_glass_vtable
.type mi_home_search_owner_hook,%function
mi_home_search_owner_hook:
    // x1 is the actual small search state. No calls, allocation or Dart frames.
    adrp x9, mi_home_search_stats
    add x9, x9, :lo12:mi_home_search_stats
    ldr x10, [x9]
    add x10, x10, #1
    str x10, [x9]
    ldur w10, [x1, #15]
    add x10, x10, x28, lsl #32
    mov x11, #64
.Lsearch_ancestor:
    cmp w10, w22
    b.eq .Lsearch_done
    cbz x11, .Lsearch_done
    sub x11, x11, #1
    ldur w12, [x10, #23]
    add x12, x12, x28, lsl #32
    cmp w12, w22
    b.eq .Lsearch_next
    ldur x13, [x12, #-1]
    ubfx x13, x13, #12, #20
    mov x14, #7895
    cmp x13, x14
    b.ne .Lsearch_next
    ldr x13, [x9, #8]
    add x13, x13, #1
    str x13, [x9, #8]
    ldur w12, [x12, #15]
    add x12, x12, x28, lsl #32
    cmp w12, w22
    b.eq .Lsearch_next
    ldur x13, [x12, #-1]
    ubfx x13, x13, #12, #20
    mov x14, #9327
    cmp x13, x14
    b.ne .Lsearch_next
    ldr x13, [x9, #16]
    add x13, x13, #1
    str x13, [x9, #16]
    mov x17, #319
    ldr w12, [x12, x17]
    add x12, x12, x28, lsl #32
    ldr x13, [x27, #64]
    cmp w12, w13
    b.eq .Lsearch_next
    cmp w12, w22
    b.eq .Lsearch_next
    ldur w12, [x12, #7]
    add x12, x12, x28, lsl #32
    cmp w12, w22
    b.eq .Lsearch_next
    ldur x12, [x12, #7]
    cbz x12, .Lsearch_next
    ldr x12, [x12]
    cbz x12, .Lsearch_next
    ldp x13, x14, [x12, #48]
    cbz x13, .Lsearch_next
    cbz x14, .Lsearch_next
    ldr x16, [x13]
    adrp x17, mi_home_search_glass_vtable
    ldr x17, [x17, :lo12:mi_home_search_glass_vtable]
    cmp x16, x17
    b.ne .Lsearch_next
    // SPSC handoff retains only native references, never raw Dart pointers.
    adrp x16, mi_home_search_queue
    add x16, x16, :lo12:mi_home_search_queue
    ldr x12, [x16]
    add x17, x16, #8
    ldar x17, [x17]
    sub x17, x12, x17
    cmp x17, #64
    b.hs .Lsearch_done
    add x17, x14, #8
.Lsearch_retain:
    ldxr x10, [x17]
    add x10, x10, #1
    stxr w11, x10, [x17]
    cbnz w11, .Lsearch_retain
    and x17, x12, #63
    add x17, x16, x17, lsl #4
    stp x13, x14, [x17, #16]
    add x12, x12, #1
    stlr x12, [x16]
    b .Lsearch_done
.Lsearch_next:
    ldur w10, [x10, #7]
    add x10, x10, x28, lsl #32
    b .Lsearch_ancestor
.Lsearch_done:
    adrp x17, mi_home_search_owner_original
    ldr x17, [x17, :lo12:mi_home_search_owner_original]
    br x17
.size mi_home_search_owner_hook,.-mi_home_search_owner_hook
.section .note.GNU-stack,"",%progbits
.text
.global mi_home_search_tap_hook
.hidden mi_home_search_tap_hook
.hidden mi_home_search_tap_original
.hidden mi_home_search_queue
.hidden mi_home_search_stats
.hidden mi_home_search_glass_vtable
.type mi_home_search_tap_hook,%function
mi_home_search_tap_hook:
    // x1 is the actual small search state. No calls, allocation or Dart frames.
    adrp x9, mi_home_search_stats
    add x9, x9, :lo12:mi_home_search_stats
    ldr x10, [x9]
    add x10, x10, #1
    str x10, [x9]
    ldur w10, [x1, #15]
    add x10, x10, x28, lsl #32
    mov x11, #64
.Lsearch_tap_ancestor:
    cmp w10, w22
    b.eq .Lsearch_tap_done
    cbz x11, .Lsearch_tap_done
    sub x11, x11, #1
    ldur w12, [x10, #23]
    add x12, x12, x28, lsl #32
    cmp w12, w22
    b.eq .Lsearch_tap_next
    ldur x13, [x12, #-1]
    ubfx x13, x13, #12, #20
    mov x14, #7895
    cmp x13, x14
    b.ne .Lsearch_tap_next
    ldr x13, [x9, #8]
    add x13, x13, #1
    str x13, [x9, #8]
    ldur w12, [x12, #15]
    add x12, x12, x28, lsl #32
    cmp w12, w22
    b.eq .Lsearch_tap_next
    ldur x13, [x12, #-1]
    ubfx x13, x13, #12, #20
    mov x14, #9327
    cmp x13, x14
    b.ne .Lsearch_tap_next
    ldr x13, [x9, #16]
    add x13, x13, #1
    str x13, [x9, #16]
    mov x17, #319
    ldr w12, [x12, x17]
    add x12, x12, x28, lsl #32
    ldr x13, [x27, #64]
    cmp w12, w13
    b.eq .Lsearch_tap_next
    cmp w12, w22
    b.eq .Lsearch_tap_next
    ldur w12, [x12, #7]
    add x12, x12, x28, lsl #32
    cmp w12, w22
    b.eq .Lsearch_tap_next
    ldur x12, [x12, #7]
    cbz x12, .Lsearch_tap_next
    ldr x12, [x12]
    cbz x12, .Lsearch_tap_next
    ldp x13, x14, [x12, #48]
    cbz x13, .Lsearch_tap_next
    cbz x14, .Lsearch_tap_next
    ldr x16, [x13]
    adrp x17, mi_home_search_glass_vtable
    ldr x17, [x17, :lo12:mi_home_search_glass_vtable]
    cmp x16, x17
    b.ne .Lsearch_tap_next
    // SPSC handoff retains only native references, never raw Dart pointers.
    adrp x16, mi_home_search_queue
    add x16, x16, :lo12:mi_home_search_queue
    ldr x12, [x16]
    add x17, x16, #8
    ldar x17, [x17]
    sub x17, x12, x17
    cmp x17, #64
    b.hs .Lsearch_tap_done
    add x17, x14, #8
.Lsearch_tap_retain:
    ldxr x10, [x17]
    add x10, x10, #1
    stxr w11, x10, [x17]
    cbnz w11, .Lsearch_tap_retain
    and x17, x12, #63
    add x17, x16, x17, lsl #4
    stp x13, x14, [x17, #16]
    add x12, x12, #1
    stlr x12, [x16]
    b .Lsearch_tap_done
.Lsearch_tap_next:
    ldur w10, [x10, #7]
    add x10, x10, x28, lsl #32
    b .Lsearch_tap_ancestor
.Lsearch_tap_done:
    adrp x17, mi_home_search_tap_original
    ldr x17, [x17, :lo12:mi_home_search_tap_original]
    br x17
.size mi_home_search_tap_hook,.-mi_home_search_tap_hook
