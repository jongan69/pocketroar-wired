#include <assert.h>
#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
#include <string.h>
#define UVC_STREAM_EOH 128
#define UVC_STREAM_ERR 64
#define UVC_STREAM_SCR 8
#define UVC_STREAM_PTS 4
#define UVC_STREAM_EOF 2
#define UVC_STREAM_FID 1
#define UVC_FRAME_FORMAT_MJPEG 7
#define LIBUVC_XFER_META_BUF_SIZE 64
#define UVC_FRAME_EVENT(...) ((void)0)
#define UVC_DEBUG(...) ((void)0)
#define MARK(...) ((void)0)
#define UNLIKELY(x) (x)
#define LIKELY(x) (x)
#define DW_TO_INT(x) ((uint32_t)(x)[0]|((uint32_t)(x)[1]<<8)|((uint32_t)(x)[2]<<16)|((uint32_t)(x)[3]<<24))
typedef struct{int is_isight;} dev_t;
typedef struct{uint8_t *outbuf,*meta_outbuf;size_t got_bytes,meta_got_bytes;uint32_t pts,last_scr;uint8_t fid,mjpeg_fid_valid,mjpeg_discard;uint32_t mjpeg_payloads,mjpeg_frames,mjpeg_faults;int frame_format;dev_t *devh;struct{size_t dwMaxVideoFrameSize;}cur_ctrl;}uvc_stream_handle_t;
static unsigned swaps;static size_t lastn;static uint8_t last[40000],buf[40000],meta[64];static dev_t dev;
static void _uvc_swap_buffers(uvc_stream_handle_t*s){assert(s->got_bytes<=sizeof last);memcpy(last,s->outbuf,s->got_bytes);lastn=s->got_bytes;swaps++;s->got_bytes=s->meta_got_bytes=s->pts=s->last_scr=0;}
#include "parser.inc"
static void reset(uvc_stream_handle_t*s,size_t cap){memset(s,0,sizeof *s);s->outbuf=buf;s->meta_outbuf=meta;s->cur_ctrl.dwMaxVideoFrameSize=cap;s->devh=&dev;s->frame_format=7;swaps=0;lastn=0;}
#define P(...) do{uint8_t z[]={__VA_ARGS__};_uvc_process_standard_mjpeg(&s,z,sizeof z);}while(0)
#define L(...) do{uint8_t z[]={__VA_ARGS__};_uvc_process_payload(&s,z,sizeof z);}while(0)
#define CHECK(n) assert(swaps==(n))
int main(void){uvc_stream_handle_t s;
 reset(&s,100);P(2,130,255,216,11,255,217);CHECK(1);assert(lastn==5);
 reset(&s,100);P(2,128,255,216,11);P(2,130,22,255,217);CHECK(1);assert(lastn==6&&last[3]==22);
 reset(&s,100);P(2,128,255);P(2,128,216,11,255);P(2,130,217);CHECK(1);assert(lastn==5);
 reset(&s,100);P(2,128,255,216,255,217);P(2,130);CHECK(1);
 reset(&s,100);P(2,130,255,216,255,217,0,0);CHECK(1);assert(lastn==4);
 reset(&s,5);P(2,128,255,216,11,22,33);P(2,130,255,217);CHECK(0);
 reset(&s,5);P(2,130,255,216,11,22,33);CHECK(0);
 reset(&s,100);P(2,128,255,216,11);P(2,131,255,216,255,217);CHECK(1);assert(lastn==4);
 reset(&s,100);P(2,128,255,216,11);P(2,192,22);P(2,130,255,217);CHECK(0);P(2,131,255,216,255,217);CHECK(1);
 reset(&s,100);P(2,128,255,216,11);_uvc_discard_standard_mjpeg(&s);P(2,130,255,217);CHECK(0);P(2,131,255,216,255,217);CHECK(1);
 reset(&s,100);P(2,134,255,216,255,217);CHECK(0);
 reset(&s,100);P(2,138,255,216,255,217);CHECK(0);
 reset(&s,100);P(10,130,255,216,255,217);CHECK(0);
 reset(&s,100);P(2,130,255,216,255,217);P(2,130,255,216,255,217);CHECK(2);P(2,130);CHECK(2);P(2,130,22,255,217);CHECK(2);
 reset(&s,100);P(2,130,255,216,255,217,42);CHECK(0);
 reset(&s,100);P(12,142,1,2,3,4,5,6,7,8,9,10,255,216,255,217);CHECK(1);
 reset(&s,100);P(2,130,1,2,255,216,255,217);CHECK(0);
 reset(&s,100);L(2,128,255,216,11);L(22,255,217);CHECK(1);assert(lastn==6);
 reset(&s,100);L(2,128,255);L(216,11,255,217);CHECK(1);assert(lastn==5);
 reset(&s,5);L(2,128,255,216,11,22,33);CHECK(0);
 reset(&s,40000);uint8_t big[16384];memset(big,11,sizeof big);big[0]=2;big[1]=128;big[2]=255;big[3]=216;_uvc_process_payload(&s,big,sizeof big);memset(big,22,sizeof big);_uvc_process_payload(&s,big,sizeof big);L(255,217);CHECK(1);assert(lastn==32768);
 puts("PASS 21 standard ISO and legacy fragmented bulk replay cases, ASan/UBSan");
}
