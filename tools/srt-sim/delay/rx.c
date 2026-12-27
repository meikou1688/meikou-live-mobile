#include "media-playback.h"
#include "media.h"
#include <obs.h>
#include <time.h>
#include <stdio.h>
#include <unistd.h>
static mp_media_t m; static volatile bool stopped; static double t0;
static double wall(void){struct timespec t;clock_gettime(CLOCK_REALTIME,&t);return t.tv_sec*1e3+t.tv_nsec/1e6;}
static void v(void*o,struct obs_source_frame*f){printf("V %.1f %.1f\n",wall(),m.v.frame_pts/1e6);fflush(stdout);}
static void vp(void*o,struct obs_source_frame*f){}
static void a(void*o,struct obs_source_audio*f){printf("A %.1f %.1f\n",wall(),m.a.frame_pts/1e6);}
static void st(void*o){stopped=true;}
int main(int c,char**g){
 struct mp_media_info i={.v_cb=v,.v_preload_cb=vp,.v_seek_cb=vp,.a_cb=a,.stop_cb=st,.path=g[1],.format="mpegts",.buffering=1024*1024,.speed=100,.ffmpeg_options=c>3?g[3]:NULL,.hardware_decoding=false};
 mp_media_init(&m,&i); mp_media_play(&m,false,false);
 double e=wall()+atof(g[2])*1000; while(!stopped&&wall()<e)usleep(50000); fflush(stdout); _exit(0);}
