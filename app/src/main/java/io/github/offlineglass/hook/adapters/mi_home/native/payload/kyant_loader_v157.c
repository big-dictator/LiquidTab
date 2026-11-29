// Root loader restricted to this single package and a root-owned fixed library.
// No arbitrary process names, code, functions, network or shell interpretation.
#define _GNU_SOURCE
#include <sys/ptrace.h>
#include <sys/uio.h>
#include <sys/wait.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <asm/ptrace.h>
#include <elf.h>
#include <dlfcn.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <errno.h>
#include <time.h>
#include <dirent.h>

static const char* library="/data/local/tmp/liquidtab-home-probe/libliquidtab_home_kyant_v157.so";
static pid_t target;
static struct user_pt_regs saved;
static int attached;
static int registers(int request,struct user_pt_regs* regs){struct iovec io={regs,sizeof(*regs)};return ptrace(request,target,(void*)NT_PRSTATUS,&io);}
static int wait_stopped(int seconds){
 int status;for(int i=0;i<seconds*100;i++){
  pid_t p=waitpid(target,&status,__WALL|WNOHANG);
  if(p==target)return WIFSTOPPED(status)?WSTOPSIG(status):-1;
  if(p<0)return -1;usleep(10000);
 }return -1;
}
static uintptr_t module_base(pid_t pid,const char* path){
 char name[64],line[2048];snprintf(name,sizeof(name),"/proc/%d/maps",pid);FILE* f=fopen(name,"r");if(!f)return 0;
 uintptr_t base=0;const char* leaf=strrchr(path,'/');leaf=leaf?leaf+1:path;
 while(fgets(line,sizeof(line),f)){
  unsigned long start,end,offset;char perm[8],mapped[1536]="";
  if(sscanf(line,"%lx-%lx %7s %lx %*s %*s %1535s",&start,&end,perm,&offset,mapped)<4||!strchr(perm,'x'))continue;
  // Launcher also maps complete library files read-only while inspecting ELF
  // metadata. They are not loaded modules and must never supply a call target.
  const char* last=strrchr(mapped,'/');if(last&&!strcmp(last+1,leaf)){base=start-offset;break;}
 }fclose(f);return base;
}
static uintptr_t remote_symbol(const char* name){
 void* local=dlsym(RTLD_DEFAULT,name);Dl_info info;
 if(!local||!dladdr(local,&info)||!info.dli_fbase)return 0;
 uintptr_t base=module_base(target,info.dli_fname);return base?base+(uintptr_t)local-(uintptr_t)info.dli_fbase:0;
}
static int remote_call(uintptr_t function,const uintptr_t* args,int count,uintptr_t* result){
 if(!function||count>8)return -1;
 struct user_pt_regs regs=saved;for(int i=0;i<count;i++)regs.regs[i]=args[i];
 regs.sp=(saved.sp-4096)&~15ULL;regs.pc=function;regs.regs[30]=0;
 if(registers(PTRACE_SETREGSET,&regs)||ptrace(PTRACE_CONT,target,0,0))return -1;
 int sig=wait_stopped(8);if(sig<0){ptrace(PTRACE_INTERRUPT,target,0,0);return -1;}
 if(registers(PTRACE_GETREGSET,&regs))return -1;
 if(sig!=SIGSEGV||regs.pc!=0){fprintf(stderr,"unexpected remote stop signal=%d pc=%lx\n",sig,(unsigned long)regs.pc);return -1;}
 *result=regs.regs[0];return 0;
}
static int write_remote(uintptr_t address,const void* bytes,size_t length){
 const unsigned char* p=bytes;
 for(size_t i=0;i<length;i+=sizeof(long)){
  long word=0;size_t n=length-i<sizeof(long)?length-i:sizeof(long);memcpy(&word,p+i,n);
  if(ptrace(PTRACE_POKEDATA,target,(void*)(address+i),(void*)word))return -1;
 }return 0;
}
static pid_t peers[1024]; static int peer_count;
static void thaw_peers(void){while(peer_count>0){pid_t p=peers[--peer_count];ptrace(PTRACE_DETACH,p,0,0);}}
static int freeze_peers(uintptr_t patch){
 char path[64];snprintf(path,sizeof(path),"/proc/%d/task",target);DIR* d=opendir(path);if(!d)return -1;
 struct dirent* ent;int failed=0;
 while((ent=readdir(d))){pid_t p=atoi(ent->d_name);if(p<2||p==target)continue;
  if(peer_count==1024||ptrace(PTRACE_ATTACH,p,0,0)){failed=1;break;}
  int status=0; if(waitpid(p,&status,__WALL)!=p||!WIFSTOPPED(status)){ptrace(PTRACE_DETACH,p,0,0);failed=1;break;}
  peers[peer_count++]=p;
  struct user_pt_regs regs;struct iovec io={&regs,sizeof(regs)};
  if(ptrace(PTRACE_GETREGSET,p,(void*)NT_PRSTATUS,&io)|| (regs.pc>=patch&&regs.pc<patch+24)){failed=1;break;}
 }
 closedir(d);if(failed){thaw_peers();return -1;}return 0;
}
static void cleanup(void){thaw_peers();if(attached){registers(PTRACE_SETREGSET,&saved);ptrace(PTRACE_DETACH,target,0,0);attached=0;}}

int main(int argc,char** argv){
 if(getuid()!=0||(argc!=3&&argc!=4)){fprintf(stderr,"root loader requires target pid and enabled state\n");return 2;}
 char* end;long pid=strtol(argv[1],&end,10);if(*end||pid<2||pid>4194304)return 2;target=pid;
 if(strcmp(argv[2],"0")&&strcmp(argv[2],"1")&&strcmp(argv[2],"2")&&strcmp(argv[2],"3")&&strcmp(argv[2],"4")&&strcmp(argv[2],"5")&&strcmp(argv[2],"6")&&strcmp(argv[2],"7")&&strcmp(argv[2],"8")&&strcmp(argv[2],"9"))return 2;
 char proc[64],name[256]={0};snprintf(proc,sizeof(proc),"/proc/%d/cmdline",target);FILE* f=fopen(proc,"r");if(!f)return 3;fread(name,1,sizeof(name)-1,f);fclose(f);
 if(strcmp(name,"com.miui.home")){fprintf(stderr,"target mismatch\n");return 3;}
 struct stat st;if(lstat(library,&st)||!S_ISREG(st.st_mode)||st.st_uid!=0||(st.st_mode&022)){fprintf(stderr,"library ownership or mode mismatch\n");return 3;}
 uintptr_t remote_mmap=remote_symbol("mmap"),remote_dlopen=remote_symbol("dlopen"),remote_dlsym=remote_symbol("dlsym"),remote_munmap=remote_symbol("munmap");
 if(!remote_mmap||!remote_dlopen||!remote_dlsym||!remote_munmap){fprintf(stderr,"missing platform exports\n");return 4;}
 if(ptrace(PTRACE_ATTACH,target,0,0)){perror("attach");return 4;}
 if(wait_stopped(4)<0){ptrace(PTRACE_DETACH,target,0,0);return 4;}
 if(registers(PTRACE_GETREGSET,&saved)){ptrace(PTRACE_DETACH,target,0,0);return 4;}
 attached=1;atexit(cleanup);
 uintptr_t args[8]={0,4096,PROT_READ|PROT_WRITE,MAP_PRIVATE|MAP_ANONYMOUS,(uintptr_t)-1,0},memory=0,handle=0,fn=0,value=0;
 int result=5;
 if(remote_call(remote_mmap,args,6,&memory)||!memory||memory>UINTPTR_MAX-4096)goto done;
 const char* method=argv[2][0]=='9'?"mi_home_set_dock_radius":argv[2][0]=='8'?"mi_home_set_widget_glass":argv[2][0]=='7'?"mi_home_set_menu_tint":argv[2][0]=='6'?"mi_home_set_glass_refraction":argv[2][0]=='5'?"mi_home_set_menu_blur":argv[2][0]=='4'?"mi_home_bridge_scene_metrics":(argv[2][0]=='3'?"mi_home_bridge_metrics":(argv[2][0]=='2'?"mi_home_bridge_status":"mi_home_bridge_set_enabled"));
 if(write_remote(memory,library,strlen(library)+1)||write_remote(memory+512,method,strlen(method)+1))goto unmap;
 args[0]=memory;args[1]=RTLD_NOW|RTLD_LOCAL|(argv[2][0]>='2'?RTLD_NOLOAD:0);
 if(remote_call(remote_dlopen,args,2,&handle)||!handle){fprintf(stderr,"target refused adapter library\n");goto unmap;}
 args[0]=handle;args[1]=memory+512;
 if(remote_call(remote_dlsym,args,2,&fn)||!fn)goto unmap;
 uintptr_t target_fn=0,patch=0;
 if(argv[2][0]<'2'){
  const char* target_name="mi_home_bridge_target";
  if(write_remote(memory+768,target_name,strlen(target_name)+1))goto unmap;
  args[0]=handle;args[1]=memory+768;if(remote_call(remote_dlsym,args,2,&target_fn)||!target_fn)goto unmap;
  if(remote_call(target_fn,args,0,&patch)||!patch||freeze_peers(patch))goto unmap;
 }
 args[0]=argv[2][0]=='1';if(argv[2][0]=='9'){if(argc!=4)goto unmap;char*tail;unsigned long v=strtoul(argv[3],&tail,10);if(*tail||v>200)goto unmap;args[0]=v;}if(argv[2][0]=='8'){if(argc!=4||(strcmp(argv[3],"0")&&strcmp(argv[3],"1")))goto unmap;args[0]=argv[3][0]=='1';}if(argv[2][0]=='7'){if(argc!=4)goto unmap;char*tail;unsigned long v=strtoul(argv[3],&tail,10);if(*tail||v>228)goto unmap;args[0]=v;}if(argv[2][0]=='5'||argv[2][0]=='6'){if(argc!=4)goto unmap;char*tail;unsigned long v=strtoul(argv[3],&tail,10);if(*tail||v>(argv[2][0]=='6'?300:10000))goto unmap;args[0]=v;}if(remote_call(fn,args,1,&value))goto unmap;if((argv[2][0]=='5'||argv[2][0]=='6'||argv[2][0]=='7'||argv[2][0]=='8'||argv[2][0]=='9')&&value!=1){fprintf(stderr,"owned menu configuration rejected\n");goto unmap;}
 thaw_peers();

 if(argv[2][0]=='5'||argv[2][0]=='6'||argv[2][0]=='7'||argv[2][0]=='8'||argv[2][0]=='9')printf("mi_home-bridge enabled=%lu pid=%d\n",(unsigned long)value,target);
 else if(argv[2][0]>='3')printf("wallpaper-updates=%lu generation=%lu pid=%d\n",(unsigned long)(value>>32),(unsigned long)(value&0xffffffff),target);
 else if(argv[2][0]=='2')printf("mi_home-probe high=%lu status=0x%lx pid=%d\n",(unsigned long)(value>>8),(unsigned long)(value&255),target);
 else printf("mi_home-bridge enabled=%lu pid=%d\n",(unsigned long)value,target);result=0;
unmap:
 thaw_peers();
 args[0]=memory;args[1]=4096;remote_call(remote_munmap,args,2,&value);
done:
 cleanup();return result;
}
