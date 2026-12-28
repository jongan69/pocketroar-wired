#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#define UNLIKELY(x) (x)
#define UVC_DEBUG(...) ((void)0)
#define UVC_ENTER() ((void)0)
#define UVC_EXIT(x) ((void)(x))
#define UVC_OPEN_EVENT(...) ((void)0)
#define LOGE(...) ((void)0)
#define UVC_VC_HEADER 1
#define UVC_SUCCESS 0
#define UVC_ERROR_INVALID_PARAM -2
#define UVC_ERROR_BUSY -6
#define UVC_ERROR_NOT_SUPPORTED -12
#define UVC_ERROR_INVALID_DEVICE -50
#define UVC_ERROR_INVALID_MODE -51
#define UVC_ERROR_OTHER -99
#define UVC_VS_PROBE_CONTROL 1
#define UVC_VS_COMMIT_CONTROL 2
#define LIBUSB_CONTROL_TRANSFER_TIMEOUT 1500
typedef int uvc_error_t;
enum uvc_req_code {UVC_SET_CUR=1,UVC_GET_CUR=129,UVC_GET_MAX=131};
enum uvc_frame_format {UVC_FRAME_FORMAT_MJPEG=7};
typedef struct {uint16_t bcdUVC;uint32_t dwClockFrequency;} synthetic_ctrl_if;
typedef struct frame {struct frame *next;unsigned wWidth,wHeight,bFrameIndex;uint32_t *intervals;uint32_t dwMinFrameInterval,dwMaxFrameInterval,dwFrameIntervalStep;} uvc_frame_desc_t;
typedef struct format {struct format *next;unsigned bFormatIndex;unsigned char guidFormat[16];uvc_frame_desc_t *frame_descs;} uvc_format_desc_t;
typedef struct stream_if {struct stream_if *next;unsigned bInterfaceNumber;uvc_format_desc_t *format_descs;} uvc_streaming_interface_t;
typedef struct {synthetic_ctrl_if ctrl_if;uvc_streaming_interface_t *stream_ifs;} uvc_device_info_t;
typedef struct {int unused;} uvc_device_t;
typedef struct {uvc_device_info_t *info;void *usb_devh;} uvc_device_handle_t;
#include "helpers.inc"
typedef struct {uvc_device_handle_t *devh;uvc_streaming_interface_t *stream_if;int running;uvc_stream_ctrl_t cur_ctrl;} uvc_stream_handle_t;
#define DL_FOREACH(head,elt) for((elt)=(head);(elt)!=NULL;(elt)=(elt)->next)
static unsigned scans,last_interface;
static int scan_result;
static uvc_error_t uvc_scan_streaming(uvc_device_t *d,uvc_device_info_t *info,int iface) {
    (void)d;(void)info;scans++;last_interface=iface;return scan_result;
}
#include "vc.inc"
static unsigned calls,fixups,claim_calls;
static int fail_call,fail_result,alter_interval,alter_frame,claim_result;
static int expected_len=48;
static unsigned char returned[48];
static int libusb_control_transfer(void *dev,uint8_t reqtype,uint8_t req,uint16_t value,uint16_t index,uint8_t *buf,uint16_t len,unsigned timeout){
    assert(dev==NULL && len==expected_len && index==4 && timeout==1500);
    assert(reqtype==(req==UVC_SET_CUR?0x21:0xA1));
    assert(value==0x0100 || value==0x0200);
    calls++;
    if(fail_call==(int)calls)return fail_result;
    if(req!=UVC_SET_CUR){
        memcpy(buf,returned,len);
        if(req==UVC_GET_CUR && alter_interval)buf[4]^=1;
        if(req==UVC_GET_CUR && alter_frame)buf[3]^=1;
    } else assert(buf[2]==1 && buf[3]==2);
    return len;
}
static void uvc_fixup_video_ctrl(uvc_device_handle_t *d,uvc_stream_ctrl_t *c){(void)d;(void)c;fixups++;}
#include "query.inc"
#include "probe.inc"
#include "commit.inc"
static int _uvc_frame_format_matches_guid(enum uvc_frame_format f,unsigned char *g){return f==UVC_FRAME_FORMAT_MJPEG && memcmp(g,"MJPG",4)==0;}
static int uvc_claim_if(uvc_device_handle_t *d,int iface){(void)d;assert(iface==4);claim_calls++;return claim_result;}
#include "select.inc"
static void le32(int off,uint32_t v){for(int i=0;i<4;i++)returned[off+i]=(uint8_t)(v>>(8*i));}
static uvc_stream_ctrl_t prepared(void){uvc_stream_ctrl_t c={0};c.bInterfaceNumber=4;c.bFormatIndex=1;c.bFrameIndex=2;c.dwFrameInterval=333333;c.dwMaxVideoFrameSize=1843200;c.dwMaxPayloadTransferSize=16384;return c;}
static void reset(void){calls=fixups=claim_calls=0;fail_call=fail_result=alter_interval=alter_frame=claim_result=0;memset(returned,0,sizeof returned);returned[2]=1;returned[3]=2;le32(4,333333);le32(18,1843200);le32(22,16384);}
int main(void){
    uvc_device_info_t info={0};uvc_device_t device={0};
    /* Exact observed Action6 VC header, no serial or raw private identifiers.
     * VC iface3, VS iface4; full class-specific VC blocks total 78 bytes. */
    const unsigned char action6[]={0x0d,0x24,0x01,0x50,0x01,0x4e,0x00,0x00,0x6c,0xdc,0x02,0x01,0x04};
    unsigned char h[sizeof action6];
    assert(uvc_parse_vc_header(&device,&info,action6,sizeof action6)==0);
    assert(info.ctrl_if.bcdUVC==0x0150 && scans==1 && last_interface==4);
    for(size_t n=0;n<sizeof action6;n++)assert(uvc_parse_vc_header(&device,&info,action6,n)==UVC_ERROR_INVALID_DEVICE);
    memcpy(h,action6,sizeof h);h[3]=0x60;assert(uvc_parse_vc_header(&device,&info,h,sizeof h)==UVC_ERROR_NOT_SUPPORTED);
    memcpy(h,action6,sizeof h);h[11]=2;assert(uvc_parse_vc_header(&device,&info,h,sizeof h)==UVC_ERROR_INVALID_DEVICE);
    memcpy(h,action6,sizeof h);h[1]=0x25;assert(uvc_parse_vc_header(&device,&info,h,sizeof h)==UVC_ERROR_INVALID_DEVICE);
    memcpy(h,action6,sizeof h);h[0]=12;assert(uvc_parse_vc_header(&device,&info,h,sizeof h)==UVC_ERROR_INVALID_DEVICE);
    scan_result=-7;assert(uvc_parse_vc_header(&device,&info,action6,sizeof action6)==-7);scan_result=0;
    for(unsigned v=0;v<3;v++){memcpy(h,action6,sizeof h);h[3]=(unsigned char[]){0,0x0a,0x10}[v];assert(uvc_parse_vc_header(&device,&info,h,sizeof h)==0);}
    puts("PASS actual Action6 UVC 1.5 VC header, member interface4, malformed/truncated lengths, unsupported version, legacy 1.0/1.0a/1.1 and scan errors");
    info.ctrl_if.bcdUVC=0x0150;uvc_device_handle_t dev={.info=&info};uint32_t intervals[]={333333,400000,0};
    /* 720p30 observed capability; exact VS descriptor indices are synthetic. */
    uvc_frame_desc_t frame={.wWidth=1280,.wHeight=720,.bFrameIndex=2,.intervals=intervals};
    uvc_format_desc_t format={.bFormatIndex=1,.guidFormat={'M','J','P','G'},.frame_descs=&frame};
    uvc_streaming_interface_t vs={.bInterfaceNumber=4,.format_descs=&format};info.stream_ifs=&vs;
    reset();uvc_stream_ctrl_t c={0};
    assert(uvc_get_stream_ctrl_format_size(&dev,&c,UVC_FRAME_FORMAT_MJPEG,1280,720,30)==0 && calls==3 && claim_calls==1 && c.dwFrameInterval==333333);
    uvc_stream_handle_t s={.devh=&dev,.stream_if=&vs};assert(uvc_stream_ctrl(&s,&c)==0 && calls==4 && s.cur_ctrl.dwFrameInterval==333333);
    puts("PASS integrated exact 48-byte GET_MAX/PROBE SET/GET/COMMIT, interface4, advertised discrete 720p30");
    for(int phase=1;phase<=3;phase++)for(int result=0;result<3;result++){
        reset();c=prepared();fail_call=phase;fail_result=(int[]){0,47,-7}[result];
        assert(uvc_get_stream_ctrl_format_size(&dev,&c,UVC_FRAME_FORMAT_MJPEG,1280,720,30)!=0 && calls==(unsigned)phase);
    }
    reset();claim_result=-6;c=prepared();assert(uvc_get_stream_ctrl_format_size(&dev,&c,UVC_FRAME_FORMAT_MJPEG,1280,720,30)==-6 && calls==0);
    reset();c=prepared();alter_interval=1;assert(uvc_probe_stream_ctrl(&dev,&c)==UVC_ERROR_INVALID_MODE && c.dwFrameInterval==333333);
    reset();c=prepared();alter_frame=1;assert(uvc_probe_stream_ctrl(&dev,&c)==UVC_ERROR_INVALID_MODE && c.bFrameIndex==2);
    reset();c=prepared();le32(22,0);assert(uvc_probe_stream_ctrl(&dev,&c)==UVC_ERROR_INVALID_MODE);
    reset();c=prepared();le32(18,0);assert(uvc_probe_stream_ctrl(&dev,&c)==UVC_ERROR_INVALID_MODE);
    reset();c=prepared();fail_call=2;fail_result=49;assert(uvc_probe_stream_ctrl(&dev,&c)!=0);
    for(int result=0;result<3;result++){reset();c=prepared();fail_call=1;fail_result=(int[]){0,47,-7}[result];s.cur_ctrl.bFormatIndex=9;assert(uvc_stream_ctrl(&s,&c)!=0 && s.cur_ctrl.bFormatIndex==9);}
    reset();c=prepared();c.dwFrameInterval=0;assert(uvc_stream_ctrl(&s,&c)!=0&&calls==0);
    reset();c=prepared();assert(uvc_get_stream_ctrl_format_size(&dev,&c,UVC_FRAME_FORMAT_MJPEG,1280,720,0)!=0&&calls==0);
    puts("PASS claim/error/zero/short/oversize, mismatched frame/rate, invalid frame/payload, failed COMMIT leaves original, rejects fps=0");
    info.ctrl_if.bcdUVC=0x0110;expected_len=34;reset();c=prepared();assert(uvc_probe_stream_ctrl(&dev,&c)==0&&calls==2);
    info.ctrl_if.bcdUVC=0x0100;expected_len=26;reset();c=prepared();assert(uvc_probe_stream_ctrl(&dev,&c)==0&&calls==2);
    puts("PASS existing valid legacy 34/26-byte probe behavior preserved");
    return 0;
}
