#include "scaffold_asm.generated.inc"
.text
.p2align 4
.global mi_home_scaffold
.hidden mi_home_scaffold
.type mi_home_scaffold,%function
mi_home_scaffold:
    adrp x16, mi_home_stack_total
    add x16, x16, :lo12:mi_home_stack_total
total_hit:
    ldxr x12, [x16]
    add x12, x12, #1
    stxr w13, x12, [x16]
    cbnz w13, total_hit
    adrp x16, mi_home_scope_return
    ldr x16, [x16, :lo12:mi_home_scope_return]
    cmp x30, x16
    b.ne fallback
    ldur x14, [x29, #-0x28]
    ldur w7, [x14, #11]
    cmp w7, #4
    b.hi fallback
    cbz w7, fallback
    ldp x9, x10, [x26, #0x60]
    add x11, x9, #144
    cmp x11, x10
    b.hs fallback
    str x11, [x26, #0x60]
    adrp x16, mi_home_scaffold_calls
    add x16, x16, :lo12:mi_home_scaffold_calls
count_hit:
    ldxr x12, [x16]
    add x12, x12, #1
    stxr w13, x12, [x16]
    cbnz w13, count_hit
    and x12, x22, #0xffffffff
    orr x12, x12, x12, lsl #32
    stp x12, x12, [x9, #0]
    stp x12, x12, [x9, #16]
    stp x12, x12, [x9, #32]
    stp x12, x12, [x9, #48]
    stp x12, x12, [x9, #64]
    stp x12, x12, [x9, #80]
    stp x12, x12, [x9, #96]
    stp x12, x12, [x9, #112]
    stp x12, x12, [x9, #128]
#ifdef LIQUIDTAB_LSP_INPROCESS
    adrp x13, mi_home_glass_tag
    ldr x13, [x13, :lo12:mi_home_glass_tag]
#else
    ldr x13, tag_glass
#endif
    str x13, [x9]
    add x0, x9, #1
    stur xzr, [x0, #0x1f]
    fmov d0, #28.0
    stur d0, [x0, #0xb]
#ifdef LIQUIDTAB_LSP_INPROCESS
    adrp x1, mi_home_glass_pool_offset
    ldr x1, [x1, :lo12:mi_home_glass_pool_offset]
    ldr x1, [x27, x1]
#else
    DOCK_GLASS_POOL
#endif
    .inst 0xb8013001
    .inst 0x1e6e1001
    .inst 0xfc017001
    ldr x13, tag_array
    str x13, [x9, #48]
    add x13, x9, #49
    ldur w1, [x14, #7]
    stur w1, [x13, #7]
    add w2, w7, #2
    stur w2, [x13, #11]
    stur w0, [x13, #15]
    ldur w3, [x14, #15]
    add x3, x3, x28, lsl #32
    ldur w4, [x3, #15]
    stur w4, [x13, #19]
    cmp w7, #4
    b.ne one_child
    ldur w4, [x3, #19]
    stur w4, [x13, #23]
one_child:
    ldr x4, tag_grow
    str x4, [x9, #80]
    add x4, x9, #81
    stur w1, [x4, #7]
    stur w2, [x4, #11]
    stur w13, [x4, #15]
    stur x4, [x29, #-0x28]
#ifdef LIQUIDTAB_LSP_INPROCESS
    adrp x2, mi_home_stack_tag
    ldr x2, [x2, :lo12:mi_home_stack_tag]
#else
    ldr x2, tag_stack
#endif
    str x2, [x9, #112]
    add x0, x9, #113
    ret
fallback:
#ifdef LIQUIDTAB_LSP_INPROCESS
    adrp x2, mi_home_stack_tag
    ldr x2, [x2, :lo12:mi_home_stack_tag]
#else
    ldr x2, tag_stack
#endif
    adrp x16, mi_home_original_allocator
    ldr x16, [x16, :lo12:mi_home_original_allocator]
    br x16
.p2align 3
#ifndef LIQUIDTAB_LSP_INPROCESS
tag_glass: .quad DOCK_GLASS_TAG
#endif
tag_array: .quad 0x5a21c
tag_grow: .quad 0x5c21c
#ifndef LIQUIDTAB_LSP_INPROCESS
tag_stack: .quad DOCK_STACK_TAG
#endif
.size mi_home_scaffold,.-mi_home_scaffold
