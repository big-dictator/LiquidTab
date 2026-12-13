#pragma once
struct EngineCall{unsigned word;const char*semantic;unsigned offset;};
struct EngineContract{const char*role;const char*semantic;unsigned kind,symbol_size,offset,target_in_window,count;const uint32_t*words;const uint32_t*masks;unsigned calls;const EngineCall*relations;bool entry,validation;int field_scale;bool optional;};
static const uint32_t engine_words_0[]={0xf81e0ffe,0xa9014ff4,0xb40000c0,0xaa0003f3,0x91002001,0x92800000};
static const uint32_t engine_masks_0[]={0xffffffff,0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_1[]={0xa9bd5ffe,0xa90157f6,0xa9024ff4,0x6f00e400,0xd0004c28,0x91346108};
static const uint32_t engine_masks_1[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0x9f00001f,0xffc003ff};
static const uint32_t engine_words_2[]={0xf81d0ffe,0xa90157f6,0xa9024ff4,0xb4000140,0xf9400008,0xaa0003f3};
static const uint32_t engine_masks_2[]={0xffffffff,0xffffffff,0xffffffff,0xff00001f,0xffffffff,0xffffffff};
static const uint32_t engine_words_3[]={0xd102c3ff,0xfd000bee,0x6d0233ed,0x6d032beb,0x6d0423e9,0xa9057bfd};
static const uint32_t engine_masks_3[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_4[]={0xaa0003f3,0x12007908,0x12007929,0x6b0a011f,0x12b0100a,0x1a9fa7e8};
static const uint32_t engine_masks_4[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_5[]={0xaa0703f6,0x1e60408a,0x1e60406b,0x2a0603f7,0x2a0503f8,0x2a0403f9};
static const uint32_t engine_masks_5[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_6[]={0xf9405bf5,0x52802b00,0x1e222000,0x1e204c6d,0x1e222020,0x1e214c6e};
static const uint32_t engine_masks_6[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_7[]={0xa94ba3fd,0xeb1d0115,0x54000160,0xb7f80df5,0xaa1503e0,0x94257dc7};
static const uint32_t engine_masks_7[]={0xffffffff,0xffffffff,0xff00001f,0xfff8001f,0xffffffff,0xfc000000};
static const EngineCall engine_calls_7[]={{5,"_Znwm",0}};
static const uint32_t engine_words_8[]={0xb940d3e9,0xb940dbeb,0x91006295,0xf94067e8,0x394383ea,0x6d09aa8b};
static const uint32_t engine_masks_8[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_9[]={0xbd402800,0xbd402821,0x52824de8,0x72a75068,0x7ea1d400,0x1e270101};
static const uint32_t engine_masks_9[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_10[]={0xa9bc67fe,0xa9015ff8,0xa90257f6,0xa9034ff4,0xaa0003f4,0x52802b00};
static const uint32_t engine_masks_10[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_11[]={0xbd402800,0xbd402821,0x52824de8,0x72a75068,0x7ea1d400,0x1e270101};
static const uint32_t engine_masks_11[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_12[]={0x2d410400,0x2d420c02,0xd65f03c0};
static const uint32_t engine_masks_12[]={0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_13[]={0xd10203ff,0x6d023bef,0x6d0333ed,0x6d042beb,0x6d0523e9,0xf90033fe};
static const uint32_t engine_masks_13[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_14[]={0x2d408841,0xbd400043,0xbd400c40,0x1e222060,0x1e204420,0x54000164};
static const uint32_t engine_masks_14[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xff00001f};
static const uint32_t engine_words_15[]={0xf9400280,0xf9400008,0xf9401508,0xd63f0100,0x14000003,0xaa1f03e1};
static const uint32_t engine_masks_15[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xfc000000,0xffffffff};
static const EngineCall engine_calls_15[]={{4,"_ZN8impeller10RenderPassC2ENSt3_fl10shared_ptrIKNS_7ContextEEERKNS_12RenderTargetE",312}};
static const uint32_t engine_words_16[]={0x39438288,0xa94d2a89,0x7100011f,0x9a801128,0x9a811149,0x9100c260,0xaa1403e1,0xa9022668,0x97fff449};
static const uint32_t engine_masks_16[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xfc000000};
static const EngineCall engine_calls_16[]={{8,"_ZN8impeller12RenderTargetC2ERKS0_",0}};
static const uint32_t engine_words_17[]={0x6db923e9,0xa9017bfd,0xa9026ffc,0xa90367fa,0xa9045ff8,0xa90557f6};
static const uint32_t engine_masks_17[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_18[]={0x6db733ed,0x6d012beb,0x6d0223e9,0xa9037bfd,0xa9046ffc,0xa90567fa};
static const uint32_t engine_masks_18[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_19[]={0x6db82beb,0x6d0123e9,0xa9027bfd,0xa9036ffc,0xa90467fa,0xa9055ff8};
static const uint32_t engine_masks_19[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_20[]={0x6dba33ed,0x6d012beb,0x6d0223e9,0xa9037bfd,0xa90457f6,0xa9054ff4};
static const uint32_t engine_masks_20[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_21[]={0xd101c3ff,0xf90023fe,0xa90557f6,0xa9064ff4,0xaa0003f3,0x2f07e600};
static const uint32_t engine_masks_21[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_22[]={0x6db63bef,0x6d0133ed,0x6d022beb,0x6d0323e9,0xa9047bfd,0xa9056ffc};
static const uint32_t engine_masks_22[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_23[]={0x6dbb23e9,0xa9017bfd,0xa9025ff8,0xa90357f6,0xa9044ff4,0xd10bc3ff};
static const uint32_t engine_masks_23[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_24[]={0xf0002a28,0x911e0108,0xf90007e8,0x910023e8,0x91006100,0x91002102,0x6ea21c20,0x3c8103e0,0x97eedc6a,0xf94002a8,0xaa1503e0,0xf941d108,0xd63f0100,0x910023e1,0x12000284,0x2a1303e2,0x52800023,0x97ffa17f};
static const uint32_t engine_masks_24[]={0x9f00001f,0xffc003ff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xfc000000,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xfc000000};
static const EngineCall engine_calls_24[]={{8,"_ZNK8impeller13RoundingRadii6ScaledERKNS_5TRectIfEE",0},{17,"_ZN8impeller6Canvas12ClipGeometryERKNS_8GeometryENS_6Entity13ClipOperationEbb",0}};
static const uint32_t engine_words_25[]={0x6db63bef,0x6d0133ed,0x6d022beb,0x6d0323e9,0xa9047bfd,0xa9056ffc,0xa90667fa,0xa9075ff8,0xa90857f6,0xa9094ff4,0xd10d43ff,0xf9400008,0x2a0503fa,0x2a0403f5,0xaa0303f8,0xaa0003f6,0xaa0203f9,0xf941d108,0xaa0103f7,0x9104c3fc,0xd63f0100,0xf9400001,0x910983e0,0x97ff59ac};
static const uint32_t engine_masks_25[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xfc000000};
static const EngineCall engine_calls_25[]={{23,"_ZNK8impeller6Canvas18GetDataSpaceHelperEv",0}};
static const uint32_t engine_words_26[]={0x91074280,0x97ff3111,0xf903e293,0xa94d4ff4,0xa94c57f6,0xf94043fe};
static const uint32_t engine_masks_26[]={0xffffffff,0xfc000000,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const EngineCall engine_calls_26[]={{1,"_ZN8impeller6Canvas15SetupRenderPassEv",0}};
static const uint32_t engine_words_27[]={0x91074000,0xd65f03c0};
static const uint32_t engine_masks_27[]={0xffffffff,0xffffffff};
static const uint32_t engine_words_28[]={0x6db923e9,0xa9017bfd,0xa9026ffc,0xa90367fa,0xa9045ff8,0xa90557f6};
static const uint32_t engine_masks_28[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_29[]={0xf9400c09,0x3dc00400,0x3d800100,0xb40000c9,0xf81f0ffe,0x91002121,0x52800020,0x97e91c0a};
static const uint32_t engine_masks_29[]={0xffffffff,0xffffffff,0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xffffffff,0xfc000000};
static const EngineCall engine_calls_29[]={{7,"__aarch64_ldadd8_relax",0}};
static const uint32_t engine_words_30[]={0xf9400800,0xb40000e0,0xf81f0ffe,0xf9400008,0xf9401508,0xd63f0100,0xb3607c20,0xf84107fe};
static const uint32_t engine_masks_30[]={0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_31[]={0xf9401c00,0xf9400009,0xf9404522,0xd61f0040};
static const uint32_t engine_masks_31[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_32[]={0x52800029,0x3d800103,0x39004109,0xd65f03c0};
static const uint32_t engine_masks_32[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_33[]={0x91010283,0xd360fd08,0xaa1403e0,0x9e670106,0x4f8710a1,0x3cc683e7};
static const uint32_t engine_masks_33[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_34[]={0xd63f0120,0x39406288,0x360004c8,0x39404268,0x7100051f,0x54000461};
static const uint32_t engine_masks_34[]={0xffffffff,0xffffffff,0xfff8001f,0xffffffff,0xffffffff,0xff00001f};
static const uint32_t engine_words_35[]={0xf9400408,0xad410021,0xad400c22,0xa942d514,0xad030101,0xad020d02};
static const uint32_t engine_masks_35[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_36[]={0xad410021,0xad400c22,0xa942d514,0xad030101,0xad020d02,0xeb15029f};
static const uint32_t engine_masks_36[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_37[]={0xad400c22,0xa942d514,0xad030101,0xad020d02,0xeb15029f,0x54000120};
static const uint32_t engine_masks_37[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xff00001f};
static const uint32_t engine_words_38[]={0xa942d514,0xad030101,0xad020d02,0xeb15029f,0x54000120,0xaa0103f3};
static const uint32_t engine_masks_38[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xff00001f,0xffffffff};
static const uint32_t engine_words_39[]={0xad030101,0xad020d02,0xeb15029f,0x54000120,0xaa0103f3,0xf8410680};
static const uint32_t engine_masks_39[]={0xffffffff,0xffffffff,0xffffffff,0xff00001f,0xffffffff,0xffffffff};
static const uint32_t engine_words_40[]={0xad020d02,0xeb15029f,0x54000120,0xaa0103f3,0xf8410680,0xaa1303e1};
static const uint32_t engine_masks_40[]={0xffffffff,0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_41[]={0xf81d0ffe,0xa90157f6,0xa9024ff4,0xaa0003f5,0x52800b00,0xaa0203f3};
static const uint32_t engine_masks_41[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_42[]={0xfc180fea,0x6d0123e9,0xa9027bfd,0xa9036ffc,0xa90467fa,0xa9055ff8};
static const uint32_t engine_masks_42[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_43[]={0x3947a3e8,0x36000fa8,0x9101c3fb,0xf9407b60,0xb4001160,0xf9400008};
static const uint32_t engine_masks_43[]={0xffffffff,0xfff8001f,0xffffffff,0xffffffff,0xff00001f,0xffffffff};
static const uint32_t engine_words_44[]={0xf94156c8,0xf9415ada,0xcb1502f6,0xf9000fe8,0xa90a6b68,0xb400009a};
static const uint32_t engine_masks_44[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xff00001f};
static const uint32_t engine_words_45[]={0xb0ffc368,0x9107a108,0x9100c3f7,0xad400500,0xaa0303f3,0xaa0203f4,0xaa0103f5,0xaa0003f6,0x3900e3ff,0xad0387e0,0xad410102,0xf03f601};
static const uint32_t engine_masks_45[]={0x9f00001f,0xffc003ff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_46[]={0x6d4d0001,0x390133ff,0x390153ff,0xea1d400,0x3cc98001,0xa9067fff,0x3d8027e2,0xf9002fff,0xf90077ff};
static const uint32_t engine_masks_46[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_47[]={0xf9405ac8,0x3cca82c0,0x3c8882e1,0xb40000c8,0x91002101,0x52800020,0x3d8003e0,0x97e64af2,0x3dc003e0,0xa94be6d8,0x3c8982e0,0xeb180336};
static const uint32_t engine_masks_47[]={0xffffffff,0xffffffff,0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xffffffff,0xfc000000,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const EngineCall engine_calls_47[]={{7,"__aarch64_ldadd8_relax",0}};
static const uint32_t engine_words_48[]={0x910063e8,0x9100c3e0,0xaa1503e1,0xaa1403e2,0xaa1303e3,0xf9006ff7,0xf90037e8,0x94004751};
static const uint32_t engine_masks_48[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xfc000000};
static const EngineCall engine_calls_48[]={{7,"_ZNK8impeller21RuntimeEffectContents6RenderERKNS_14ContentContextERKNS_6EntityERNS_10RenderPassE",0}};
static const uint32_t engine_words_49[]={0xf9404668,0xf9404be0,0x52800043,0x39406109,0xf940000a,0xa9422d0c};
static const uint32_t engine_masks_49[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_50[]={0xa9ba7bfd,0xa9016ffc,0xa90267fa,0xa9035ff8,0xa90457f6,0xa9054ff4};
static const uint32_t engine_masks_50[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_51[]={0x9100c000,0xd65f03c0};
static const uint32_t engine_masks_51[]={0xffffffff,0xffffffff};
static const uint32_t engine_words_52[]={0x2d430400,0xd65f03c0};
static const uint32_t engine_masks_52[]={0xffffffff,0xffffffff};
static const uint32_t engine_words_53[]={0xbd401800,0xbd402001,0xbd403002,0xbd402803,0xd65f03c0};
static const uint32_t engine_masks_53[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_54[]={0xd10703ff,0xa91b7bfd,0xaa0003e8,0x910033e0,0x91002101,0x91006102};
static const uint32_t engine_masks_54[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_55[]={0x91002001,0x91006002,0xaa0803e0,0x1400009c};
static const uint32_t engine_masks_55[]={0xffffffff,0xffffffff,0xffffffff,0xfc000000};
static const EngineCall engine_calls_55[]={{3,"_ZN8impeller12_GLOBAL__N_125ComputeSuperellipseParamsERKNS_5TRectIfEERKNS_13RoundingRadiiE",0}};
static const uint32_t engine_words_56[]={0xd10203ff,0xa9055ffe,0xa90657f6,0xa9074ff4,0xd53bd055,0xaa0003f4};
static const uint32_t engine_masks_56[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_57[]={0xd102c3ff,0xf90043fe,0xa90957f6,0xa90a4ff4,0xd53bd055,0xaa0003f4};
static const uint32_t engine_masks_57[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_58[]={0xa9be57fe,0xa9014ff4,0xaa0003f5,0x911d0000,0xaa0203f3,0xaa0103f4};
static const uint32_t engine_masks_58[]={0xffffffff,0xffffffff,0xffffffff,0xffc003ff,0xffffffff,0xffffffff};
static const uint32_t engine_words_59[]={0xa9be57fe,0xa9014ff4,0xaa0003f5,0x911ce000,0xaa0203f3,0xaa0103f4};
static const uint32_t engine_masks_59[]={0xffffffff,0xffffffff,0xffffffff,0xffc003ff,0xffffffff,0xffffffff};
static const uint32_t engine_words_60[]={0xf94027e1,0xf9000fe8,0xb94047e8,0x2a1f03e5,0x9101a3e0,0x12000386,0xaa1903e2,0x12000107,0xaa1803e3,0xaa1703e4,0xa9027fff,0xb90013fa,0xa90077fb,0x97f7cf79,0xf94037f4};
static const uint32_t engine_masks_60[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xfc000000,0xffffffff};
static const EngineCall engine_calls_60[]={{13,"_ZN8impeller20DisplayListToTextureERK5sk_spIN7flutter11DisplayListEENS_5TSizeIlEERNS_11AiksContextEbbbNSt3_fl17basic_string_viewIcNSA_11char_traitsIcEEEENS_12RenderTarget10ColorGamutERKNS_6MatrixES7_",0}};
static const uint32_t engine_words_61[]={0x97f7cf79,0xf94037f4,0xb40005f4,0x52801700,0x940b8e25,0xf9403be8};
static const uint32_t engine_masks_61[]={0xfc000000,0xffffffff,0xff00001f,0xffffffff,0xfc000000,0xffffffff};
static const EngineCall engine_calls_61[]={{0,"_ZN8impeller20DisplayListToTextureERK5sk_spIN7flutter11DisplayListEENS_5TSizeIlEERNS_11AiksContextEbbbNSt3_fl17basic_string_viewIcNSA_11char_traitsIcEEEENS_12RenderTarget10ColorGamutERKNS_6MatrixES7_",0},{4,"_Znwm",0}};
static const uint32_t engine_words_62[]={0xf94037f4,0xb40005f4,0x52801700,0x940b8e25,0xf9403be8,0x4f03f600};
static const uint32_t engine_masks_62[]={0xffffffff,0xff00001f,0xffffffff,0xfc000000,0xffffffff,0xffffffff};
static const EngineCall engine_calls_62[]={{3,"_Znwm",0}};
static const uint32_t engine_words_63[]={0xd10183ff,0xa90457fe,0xa9054ff4,0xaa0203f4,0xaa0003f3,0x3901001f};
static const uint32_t engine_masks_63[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_64[]={0xd10683ff,0xf900a3fd,0xa9156ffe,0xa91667fa,0xa9175ff8,0xa91857f6};
static const uint32_t engine_masks_64[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_65[]={0xa9be57fe,0xa9014ff4,0xf9400814,0xb4000214,0x91002281,0x52800020,0x97e01ed1,0xf9401293};
static const uint32_t engine_masks_65[]={0xffffffff,0xffffffff,0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xfc000000,0xffffffff};
static const EngineCall engine_calls_65[]={{6,"__aarch64_ldadd4_relax",0}};
static const uint32_t engine_words_66[]={0xf940080a,0xb400016a,0xf9401949,0x3cc28140,0x3d800100,0xb40000c9};
static const uint32_t engine_masks_66[]={0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xffffffff,0xff00001f};
static const uint32_t engine_words_67[]={0xf9400808,0xb4000068,0xf9400d00,0xd65f03c0,0xaa1f03e0,0xd65f03c0};
static const uint32_t engine_masks_67[]={0xffffffff,0xff00001f,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_68[]={0xf81d0ffe,0xa90157f6,0xa9024ff4,0xaa0303f3,0xaa0103f4,0xb40002c2};
static const uint32_t engine_masks_68[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xff00001f};
static const uint32_t engine_words_69[]={0xa9ba7bfd,0xa9016ffc,0xa90267fa,0xa9035ff8,0xa90457f6,0xa9054ff4};
static const uint32_t engine_masks_69[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_70[]={0xf81c0ffe,0xa9015ff8,0xa90257f6,0xa9034ff4,0xaa0003f4,0xeb000037};
static const uint32_t engine_masks_70[]={0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_88[]={0x3d80d000,0x5400daa0,0xa953a269,0x52804c0b,0x8b090108,0xf9409269};
static const uint32_t engine_masks_88[]={0xffc003ff,0xff00001f,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const uint32_t engine_words_89[]={0x390d467f,0xf94012a0,0xb5000197,0xb5000160,0xf9400ea8,0xb5000128};
static const uint32_t engine_masks_89[]={0xffc003ff,0xffffffff,0xff00001f,0xff00001f,0xffffffff,0xff00001f};
static const uint32_t engine_words_90[]={0x394d4668,0x360003c8,0xbd451261,0xbd451e62,0xbd450e60,0x1e202028};
static const uint32_t engine_masks_90[]={0xffc003ff,0xfff8001f,0xffffffff,0xffffffff,0xffffffff,0xffffffff};
static const EngineContract engine_contracts[]={
{"kEngineReleaseTexture","_ZN8impeller10BufferViewD2Ev",2,112,0,0,6,engine_words_0,engine_masks_0,0,nullptr,true,false,-1,false},
{"_ZN7flutter17DlBlurImageFilterC2EPKS0_@verified-structure","_ZN7flutter17DlBlurImageFilterC2EPKS0_",2,432,0,0,6,engine_words_1,engine_masks_1,0,nullptr,true,false,-1,false},
{"kNativeNeedsReadback","_ZN7flutterL21BackdropNeedsReadbackEPKNS_13DlImageFilterE",2,572,0,0,6,engine_words_2,engine_masks_2,0,nullptr,true,false,-1,false},
{"kNativeMenuBlurMake","_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib",2,748,0,0,6,engine_words_3,engine_masks_3,0,nullptr,true,false,-1,true},
{"_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib@verified-structure","_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib",2,748,0,0,6,engine_words_4,engine_masks_4,0,nullptr,false,false,-1,true},
{"_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib@verified-structure","_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib",2,748,0,0,6,engine_words_5,engine_masks_5,0,nullptr,false,false,-1,true},
{"_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib@verified-structure","_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib",2,748,0,0,6,engine_words_6,engine_masks_6,0,nullptr,false,false,-1,true},
{"_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib@verified-structure","_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib",2,748,0,0,6,engine_words_7,engine_masks_7,1,engine_calls_7,false,false,-1,true},
{"_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib@verified-structure","_ZN7flutter17DlBlurImageFilter4MakeEffNS_10DlTileModeEiiidiiNSt3_fl6vectorIiNS2_9allocatorIiEEEES6_ddddliib",2,748,0,0,6,engine_words_8,engine_masks_8,0,nullptr,false,false,-1,true},
{"kNativeClassicEquals","_ZNK7flutter28DlClassicBlurRectImageFilter7equals_ERKNS_13DlImageFilterE",2,532,0,0,6,engine_words_9,engine_masks_9,0,nullptr,true,false,-1,true},
{"kNativeGlassShared/kSearchShared","_ZNK7flutter18DlGlassImageFilter6sharedEv",2,512,0,0,6,engine_words_10,engine_masks_10,0,nullptr,true,false,-1,false},
{"kNativeGlassEquals","_ZNK7flutter18DlGlassImageFilter7equals_ERKNS_13DlImageFilterE",2,1340,0,0,6,engine_words_11,engine_masks_11,0,nullptr,true,false,-1,false},
{"kEngineGeoRect","_ZNK8impeller15EllipseGeometry10GetGeoRectEv",2,12,0,0,3,engine_words_12,engine_masks_12,0,nullptr,true,false,-1,false},
{"kEngineMakeSuperellipse","_ZN8impeller22RoundSuperellipseParam15MakeBoundsRadiiERKNS_5TRectIfEERKNS_13RoundingRadiiE",2,1396,0,0,6,engine_words_13,engine_masks_13,0,nullptr,true,false,-1,false},
{"_ZNK8impeller13RoundingRadii6ScaledERKNS_5TRectIfEE@verified-structure","_ZNK8impeller13RoundingRadii6ScaledERKNS_5TRectIfEE",2,676,0,0,6,engine_words_14,engine_masks_14,0,nullptr,true,false,-1,false},
{"_ZN8impeller10RenderPassC2ENSt3_fl10shared_ptrIKNS_7ContextEEERKNS_12RenderTargetE@verified-structure","_ZN8impeller10RenderPassC2ENSt3_fl10shared_ptrIKNS_7ContextEEERKNS_12RenderTargetE",2,576,0,0,6,engine_words_15,engine_masks_15,1,engine_calls_15,false,false,-1,false},
{"_ZN8impeller10RenderPassC2ENSt3_fl10shared_ptrIKNS_7ContextEEERKNS_12RenderTargetE@verified-structure","_ZN8impeller10RenderPassC2ENSt3_fl10shared_ptrIKNS_7ContextEEERKNS_12RenderTargetE",2,576,0,0,9,engine_words_16,engine_masks_16,1,engine_calls_16,false,false,-1,false},
{"kEngineRuntimeStage","_ZN8impeller12RuntimeStageC2EPKNS_2fb12RuntimeStageERKNSt3_fl10shared_ptrIN3fml7MappingEEE",2,2708,0,0,6,engine_words_17,engine_masks_17,0,nullptr,true,false,-1,false},
{"kEngineSaveLayer","_ZN8impeller6Canvas9SaveLayerERKNS_5PaintENSt3_fl8optionalINS_5TRectIfEEEEPKN7flutter13DlImageFilterENS_20ContentBoundsPromiseEjbNS5_IlEENS5_ImEE",2,17380,0,0,6,engine_words_18,engine_masks_18,0,nullptr,true,false,-1,false},
{"kEngineClipGeometry","_ZN8impeller6Canvas12ClipGeometryERKNS_8GeometryENS_6Entity13ClipOperationEbb",2,7244,0,0,6,engine_words_19,engine_masks_19,0,nullptr,true,false,-1,false},
{"kEngineGetLocalCoverage","_ZNK8impeller6Canvas21GetLocalCoverageLimitEb",2,1044,0,0,6,engine_words_20,engine_masks_20,0,nullptr,true,false,-1,true},
{"kEngineConsumeBackdrop","_ZN8impeller13PassBlurState17ConsumePendingAHBEv",2,596,0,0,6,engine_words_21,engine_masks_21,0,nullptr,true,false,-1,true},
{"kEngineHyperMaterial","_ZN8impeller6Canvas17DrawHyperMaterialEPKN7flutter13DlImageFilterERKNS_5TRectIfEERKNSt3_fl8optionalIS6_EENSA_IlEENSA_ImEEf",2,22564,0,0,6,engine_words_22,engine_masks_22,0,nullptr,true,false,-1,false},
{"kEngineEndReplay","_ZN8impeller6Canvas9EndReplayEv",2,5272,0,0,6,engine_words_23,engine_masks_23,0,nullptr,true,false,-1,false},
{"_ZN8impeller16DlDispatcherBase21clipRoundSuperellipseERKNS_17RoundSuperellipseEN7flutter8DlClipOpEbb@verified-structure","_ZN8impeller16DlDispatcherBase21clipRoundSuperellipseERKNS_17RoundSuperellipseEN7flutter8DlClipOpEbb",2,824,0,0,18,engine_words_24,engine_masks_24,2,engine_calls_24,false,false,-1,false},
{"kWidgetImage_draw","_ZN8impeller16DlDispatcherBase13drawImageRectE5sk_spIN7flutter7DlImageEERKNS_5TRectIfEES8_NS2_15DlImageSamplingEbNS2_19DlSrcRectConstraintE",2,8060,0,0,24,engine_words_25,engine_masks_25,1,engine_calls_25,true,false,-1,true},
{"_ZN8impeller18CanvasDlDispatcherC2ERNS_14ContentContextERNS_12RenderTargetEbbNS_9BlendModeENS_5TRectIiEE@verified-structure","_ZN8impeller18CanvasDlDispatcherC2ERNS_14ContentContextERNS_12RenderTargetEbbNS_9BlendModeENS_5TRectIiEE",2,1304,0,0,6,engine_words_26,engine_masks_26,1,engine_calls_26,false,false,-1,true},
{"_ZN8impeller18CanvasDlDispatcher9GetCanvasEv@verified-structure","_ZN8impeller18CanvasDlDispatcher9GetCanvasEv",2,8,0,0,2,engine_words_27,engine_masks_27,0,nullptr,true,false,-1,true},
{"kWidgetSnapshot_target","_ZN8impeller20DisplayListToTextureERK5sk_spIN7flutter11DisplayListEENS_5TSizeIlEERNS_11AiksContextEbbbNSt3_fl17basic_string_viewIcNSA_11char_traitsIcEEEENS_12RenderTarget10ColorGamutERKNS_6MatrixES7_",2,3544,0,0,6,engine_words_28,engine_masks_28,0,nullptr,true,false,-1,true},
{"_ZNK7flutter14AndroidContext18GetImpellerContextEv@verified-structure","_ZNK7flutter14AndroidContext18GetImpellerContextEv",2,40,0,0,8,engine_words_29,engine_masks_29,1,engine_calls_29,true,false,-1,true},
{"kWidgetImage_impeller_size","_ZNK8impeller15DlImageImpeller7GetSizeEv",2,36,0,0,8,engine_words_30,engine_masks_30,0,nullptr,true,false,-1,true},
{"_ZNK8impeller19ColorSourceContents11GetCoverageERKNS_6EntityE@verified-structure","_ZNK8impeller19ColorSourceContents11GetCoverageERKNS_6EntityE",2,16,0,0,4,engine_words_31,engine_masks_31,0,nullptr,true,false,-1,false},
{"_ZNK8impeller15EllipseGeometry11GetCoverageERKNS_6MatrixE@verified-structure","_ZNK8impeller15EllipseGeometry11GetCoverageERKNS_6MatrixE",2,356,0,0,4,engine_words_32,engine_masks_32,0,nullptr,false,false,-1,false},
{"_ZNK8impeller14FilterContents11GetCoverageERKNS_6EntityE@verified-structure","_ZNK8impeller14FilterContents11GetCoverageERKNS_6EntityE",2,532,0,0,6,engine_words_33,engine_masks_33,0,nullptr,false,false,-1,true},
{"_ZNK8impeller14FilterContents11GetCoverageERKNS_6EntityE@verified-structure","_ZNK8impeller14FilterContents11GetCoverageERKNS_6EntityE",2,532,0,0,6,engine_words_34,engine_masks_34,0,nullptr,false,false,-1,true},
{"_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE@verified-structure","_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE",2,84,0,0,6,engine_words_35,engine_masks_35,0,nullptr,false,false,-1,true},
{"_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE@verified-structure","_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE",2,84,0,0,6,engine_words_36,engine_masks_36,0,nullptr,false,false,-1,true},
{"_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE@verified-structure","_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE",2,84,0,0,6,engine_words_37,engine_masks_37,0,nullptr,false,false,-1,true},
{"_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE@verified-structure","_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE",2,84,0,0,6,engine_words_38,engine_masks_38,0,nullptr,false,false,-1,true},
{"_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE@verified-structure","_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE",2,84,0,0,6,engine_words_39,engine_masks_39,0,nullptr,false,false,-1,true},
{"_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE@verified-structure","_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE",2,84,0,0,6,engine_words_40,engine_masks_40,0,nullptr,false,false,-1,true},
{"kEngineMakeTextureInput","_ZN8impeller11FilterInput4MakeENSt3_fl10shared_ptrINS_7TextureEEENS_6MatrixE",2,128,0,0,6,engine_words_41,engine_masks_41,0,nullptr,true,false,-1,true},
{"kEngineRuntimeRender","_ZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNSt3_fl6vectorINS1_10shared_ptrINS_11FilterInputEEENS1_9allocatorIS5_EEEERKNS_14ContentContextERKNS_6EntityERKNS_6MatrixERKNS_5TRectIfEERKNS1_8optionalISL_EE",2,2180,0,0,6,engine_words_42,engine_masks_42,0,nullptr,true,false,-1,false},
{"kRuntimeSnapshotJoin","_ZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNSt3_fl6vectorINS1_10shared_ptrINS_11FilterInputEEENS1_9allocatorIS5_EEEERKNS_14ContentContextERKNS_6EntityERKNS_6MatrixERKNS_5TRectIfEERKNS1_8optionalISL_EE",2,2180,0,0,6,engine_words_43,engine_masks_43,0,nullptr,false,false,-1,false},
{"_ZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNSt3_fl6vectorINS1_10shared_ptrINS_11FilterInputEEENS1_9allocatorIS5_EEEERKNS_14ContentContextERKNS_6EntityERKNS_6MatrixERKNS_5TRectIfEERKNS1_8optionalISL_EE@verified-structure","_ZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNSt3_fl6vectorINS1_10shared_ptrINS_11FilterInputEEENS1_9allocatorIS5_EEEERKNS_14ContentContextERKNS_6EntityERKNS_6MatrixERKNS_5TRectIfEERKNS1_8optionalISL_EE",2,2180,0,0,6,engine_words_44,engine_masks_44,0,nullptr,false,false,-1,false},
{"_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_@verified-structure","_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_",2,768,0,0,12,engine_words_45,engine_masks_45,0,nullptr,false,false,-1,false},
{"_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_@verified-structure","_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_",2,768,0,0,9,engine_words_46,engine_masks_46,0,nullptr,false,false,-1,false},
{"_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_@verified-structure","_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_",2,768,0,0,12,engine_words_47,engine_masks_47,1,engine_calls_47,false,false,-1,false},
{"_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_@verified-structure","_ZNSt3_fl10__function6__funcIZNK8impeller27RuntimeEffectFilterContents12RenderFilterERKNS_6vectorINS_10shared_ptrINS2_11FilterInputEEENS_9allocatorIS7_EEEERKNS2_14ContentContextERKNS2_6EntityERKNS2_6MatrixERKNS2_5TRectIfEERKNS_8optionalISN_EEE{lambda}NS8_ISU_EEFbSF_SI_RNS2_10RenderPassEEEclESF_SI_SX_",2,768,0,0,8,engine_words_48,engine_masks_48,1,engine_calls_48,false,false,-1,false},
{"_ZNK8impeller21RuntimeEffectContents14RegisterShaderERKNS_14ContentContextE@verified-structure","_ZNK8impeller21RuntimeEffectContents14RegisterShaderERKNS_14ContentContextE",2,2432,0,0,6,engine_words_49,engine_masks_49,0,nullptr,false,true,-1,false},
{"_ZNK8impeller21RuntimeEffectContents6RenderERKNS_14ContentContextERKNS_6EntityERNS_10RenderPassE@verified-structure","_ZNK8impeller21RuntimeEffectContents6RenderERKNS_14ContentContextERKNS_6EntityERNS_10RenderPassE",2,3392,0,0,6,engine_words_50,engine_masks_50,0,nullptr,true,false,-1,false},
{"_ZNK8impeller16FillPathGeometry9GetSourceEv@verified-structure","_ZNK8impeller16FillPathGeometry9GetSourceEv",2,8,0,0,2,engine_words_51,engine_masks_51,0,nullptr,true,false,-1,false},
{"kEngineGeoRadii","_ZNK8impeller17RoundRectGeometry11GetGeoRadiiEv",2,8,0,0,2,engine_words_52,engine_masks_52,0,nullptr,true,false,-1,false},
{"kEngineGeoRadii4","_ZNK8impeller25RoundSuperellipseGeometry12GetGeoRadii4Ev",2,20,0,0,5,engine_words_53,engine_masks_53,0,nullptr,true,false,-1,false},
{"_ZNK8impeller25RoundSuperellipseGeometry16GetSuperellipseNEv@verified-structure","_ZNK8impeller25RoundSuperellipseGeometry16GetSuperellipseNEv",2,100,0,0,6,engine_words_54,engine_masks_54,0,nullptr,true,false,-1,false},
{"_ZNK8impeller25RoundSuperellipseGeometry21GetSuperellipseParamsEv@verified-structure","_ZNK8impeller25RoundSuperellipseGeometry21GetSuperellipseParamsEv",2,16,0,0,4,engine_words_55,engine_masks_55,1,engine_calls_55,true,false,-1,false},
{"kDockScheduleFrame","_ZN7flutter5Shell27OnPlatformViewScheduleFrameEv",2,360,0,0,6,engine_words_56,engine_masks_56,0,nullptr,true,false,-1,false},
{"kSemanticsEnabled/kShellSemantics","_ZN7flutter5Shell33OnPlatformViewSetSemanticsEnabledEb",2,404,0,0,6,engine_words_57,engine_masks_57,0,nullptr,true,false,-1,false},
{"kShellFrame","_ZN7flutter5Shell20OnAnimatorBeginFrameEN3fml9TimePointEm",2,108,0,0,6,engine_words_58,engine_masks_58,0,nullptr,true,false,-1,false},
{"kShellFrameThunk","_ZThn8_N7flutter5Shell20OnAnimatorBeginFrameEN3fml9TimePointEm",2,108,0,0,6,engine_words_59,engine_masks_59,0,nullptr,true,false,-1,false},
{"_ZN7flutter12_GLOBAL__N_120DoMakeRasterSnapshotERK5sk_spINS_11DisplayListEEN8impeller5TSizeIiEEbbRKNSt3_fl12basic_stringIcNS9_11char_traitsIcEENS9_9allocatorIcEEEERKNS9_10shared_ptrINS6_11AiksContextEEE@verified-structure","_ZN7flutter12_GLOBAL__N_120DoMakeRasterSnapshotERK5sk_spINS_11DisplayListEEN8impeller5TSizeIiEEbbRKNSt3_fl12basic_stringIcNS9_11char_traitsIcEENS9_9allocatorIcEEEERKNS9_10shared_ptrINS6_11AiksContextEEE",2,1848,0,0,15,engine_words_60,engine_masks_60,1,engine_calls_60,false,false,-1,true},
{"kWidgetSnapshot_call","_ZN7flutter12_GLOBAL__N_120DoMakeRasterSnapshotERK5sk_spINS_11DisplayListEEN8impeller5TSizeIiEEbbRKNSt3_fl12basic_stringIcNS9_11char_traitsIcEENS9_9allocatorIcEEEERKNS9_10shared_ptrINS6_11AiksContextEEE",2,1848,0,0,6,engine_words_61,engine_masks_61,2,engine_calls_61,false,false,-1,true},
{"kWidgetSnapshot_continuation","_ZN7flutter12_GLOBAL__N_120DoMakeRasterSnapshotERK5sk_spINS_11DisplayListEEN8impeller5TSizeIiEEbbRKNSt3_fl12basic_stringIcNS9_11char_traitsIcEENS9_9allocatorIcEEEERKNS9_10shared_ptrINS6_11AiksContextEEE",2,1848,0,0,6,engine_words_62,engine_masks_62,1,engine_calls_62,false,false,-1,true},
{"kEngineInitCompose","_ZN5tonic13FfiDispatcherIN7flutter11ImageFilterEMS2_FvPS2_S3_EXadL_ZNS2_17initComposeFilterES3_S3_EEE4CallEPNS_13DartWrappableES8_S8_",2,548,0,0,6,engine_words_63,engine_masks_63,0,nullptr,true,false,-1,true},
{"kEngineInitShader","_ZN5tonic13FfiDispatcherIN7flutter11ImageFilterEMS2_FvPNS1_22ReusableFragmentShaderEEXadL_ZNS2_10initShaderES4_EEE4CallEPNS_13DartWrappableES9_",2,556,0,0,6,engine_words_64,engine_masks_64,0,nullptr,true,false,-1,false},
{"kWidgetImage_gpu_size","_ZNK7flutter10DlImageGPU7GetSizeEv",2,104,0,0,8,engine_words_65,engine_masks_65,1,engine_calls_65,true,false,-1,true},
{"_ZNK7flutter26DlDeferredImageGPUImpeller16impeller_textureEv@verified-structure","_ZNK7flutter26DlDeferredImageGPUImpeller16impeller_textureEv",2,56,0,0,6,engine_words_66,engine_masks_66,0,nullptr,true,false,-1,true},
{"_ZNK7flutter26DlDeferredImageGPUImpeller7GetSizeEv@verified-structure","_ZNK7flutter26DlDeferredImageGPUImpeller7GetSizeEv",2,24,0,0,6,engine_words_67,engine_masks_67,0,nullptr,true,false,-1,true},
{"kGuardReclaimHelper","_ZN7flutter12_GLOBAL__N_120madvise_skipping_pinEPvmPKNS0_8PinRangeEPm",2,168,0,0,6,engine_words_68,engine_masks_68,0,nullptr,true,false,-1,false},
{"kGuardReleaseCold","_ZN7flutter28ReleaseApkAndSoColdMmapPagesEi",2,2076,0,0,6,engine_words_69,engine_masks_69,0,nullptr,true,false,-1,false},
{"_ZN7flutterL22madvise_resident_pagesEmmlPKNS_12_GLOBAL__N_18PinRangeE@verified-structure","_ZN7flutterL22madvise_resident_pagesEmmlPKNS_12_GLOBAL__N_18PinRangeE",2,292,0,0,6,engine_words_70,engine_masks_70,0,nullptr,true,false,-1,false},
{"kVtMapping","_ZTVN3fml15NonOwnedMappingE",1,56,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kVtBlurFilter","_ZTVN7flutter17DlBlurImageFilterE",1,208,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kVtBlurRect","_ZTVN7flutter21DlBlurRectImageFilterE",1,208,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kVtClassicBlurRect","_ZTVN7flutter28DlClassicBlurRectImageFilterE",1,208,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kVtComposeFilter","_ZTVN7flutter20DlComposeImageFilterE",1,208,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kVtRuntimeFilter","_ZTVN7flutter26DlRuntimeEffectImageFilterE",1,208,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kMenuContinuousPathVtable","_ZTVN8impeller19RoundRectPathSourceE",1,72,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kVtGlassFilter","_ZTVN7flutter18DlGlassImageFilterE",1,208,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kWidgetImage_canvas_vtable","_ZTVN8impeller18CanvasDlDispatcherE",1,960,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kWidgetImage_impeller_vtable","_ZTVN8impeller15DlImageImpellerE",1,168,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kVtRuntimeEffect","_ZTVN7flutter23DlRuntimeEffectImpellerE",1,56,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kVtRoundRect","_ZTVN8impeller17RoundRectGeometryE",1,192,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kVtFillRoundRect","_ZTVN8impeller21FillRoundRectGeometryE",1,200,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kMenuContinuousVtable/kVtRoundSuperellipse","_ZTVN8impeller25RoundSuperellipseGeometryE",1,192,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,false},
{"kWidgetImage_gpu_vtable","_ZTVN7flutter10DlImageGPUE",1,168,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kWidgetImage_image_vtable","_ZTVN7flutter26DlDeferredImageGPUImpellerE",1,168,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kWidgetImage_wrapper_vtable","_ZTVN7flutter26DlDeferredImageGPUImpeller12ImageWrapperE",1,32,16,0,0,nullptr,nullptr,0,nullptr,false,false,-1,true},
{"kNativeMaterialRect","_ZN8impeller6Canvas12ClipGeometryERKNS_8GeometryENS_6Entity13ClipOperationEbb",2,7244,0,0,6,engine_words_88,engine_masks_88,0,nullptr,false,false,4,false},
{"kNativeMaterialHasShape","_ZN8impeller6Canvas9SaveLayerERKNS_5PaintENSt3_fl8optionalINS_5TRectIfEEEEPKN7flutter13DlImageFilterENS_20ContentBoundsPromiseEjbNS5_IlEENS5_ImEE",2,17380,0,0,6,engine_words_89,engine_masks_89,0,nullptr,false,false,0,false},
{"kNativeMaterialHasShapeRead","_ZN8impeller6Canvas17DrawHyperMaterialEPKN7flutter13DlImageFilterERKNS_5TRectIfEERKNSt3_fl8optionalIS6_EENSA_IlEENSA_ImEEf",2,22564,0,0,6,engine_words_90,engine_masks_90,0,nullptr,false,false,0,false},
};
static constexpr unsigned home_engine_contract_count=sizeof(engine_contracts)/sizeof(engine_contracts[0]);
