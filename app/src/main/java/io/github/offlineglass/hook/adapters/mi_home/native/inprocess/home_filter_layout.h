#pragma once

// Shared by the resolver and the in-process material payload. All sizes in bytes.
struct HomeFilterLayout {
 unsigned snapshot_stack=0, valid_offset=0, sampler_stride=0;
 unsigned sampler_bytes()const{return 2*sampler_stride;}
 unsigned background_pair()const{return sampler_bytes()-2*sizeof(void*);}
};
