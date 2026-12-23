/* Actual pinned UVC query function and header macros, fake libusb wire endpoint.
 * Descriptor indices are synthetic, not Sony or DJI USB captures. */
#include <assert.h>
#include <stdint.h>
#include <string.h>
#include <stdio.h>
#define UNLIKELY(x) (x)
#define UVC_DEBUG(...) ((void)0)
#define LOGE(...) ((void)0)
#define UVC_SUCCESS 0
#define UVC_ERROR_OTHER -99
#define UVC_VS_PROBE_CONTROL 1
#define UVC_VS_COMMIT_CONTROL 2
#define LIBUSB_CONTROL_TRANSFER_TIMEOUT 1500
typedef int uvc_error_t;
enum uvc_req_code { UVC_SET_CUR=1, UVC_GET_CUR=129 };
typedef struct { uint16_t bcdUVC; uint32_t dwClockFrequency; } synthetic_ctrl_if;
typedef struct { synthetic_ctrl_if ctrl_if; } synthetic_device_info;
typedef struct { synthetic_device_info *info; void *usb_devh; } uvc_device_handle_t;
#include "pinned-control-helpers.inc"
static unsigned calls,fixups;
static int scripted_result,expected_probe,expected_len,expected_req;
static uint8_t expected[48];
static int libusb_control_transfer(void *device,uint8_t request_type,uint8_t request,
    uint16_t value,uint16_t index,uint8_t *buf,uint16_t len,unsigned timeout) {
    assert(device==NULL && request==expected_req && len==expected_len);
    assert(request_type==(request==UVC_SET_CUR?0x21:0xa1));
    assert(value==(expected_probe?0x0100:0x0200) && index==3 && timeout==1500);
    calls++;
    if(request==UVC_SET_CUR) assert(memcmp(buf,expected,len)==0);
    else if(scripted_result>0) memcpy(buf,expected,(size_t)scripted_result);
    return scripted_result;
}
static void uvc_fixup_video_ctrl(uvc_device_handle_t *devh,uvc_stream_ctrl_t *ctrl) {
    (void)devh;(void)ctrl;fixups++;
}
#include "pinned-control-query.inc"
static void le32(unsigned offset,uint32_t value) {
    for(unsigned i=0;i<4;i++) expected[offset+i]=(uint8_t)(value>>(8*i));
}
static void fixture(uint32_t interval) {
    memset(expected,0,sizeof expected);
    expected[0]=1;expected[2]=2;expected[3]=4;
    le32(4,interval);
    expected[8]=11;expected[10]=12;expected[12]=13;expected[14]=14;expected[16]=15;
    le32(18, 1843200);le32(22,16384);le32(26,48000000);
    expected[30]=3;expected[31]=1;expected[32]=1;expected[33]=1;
    expected[34]=4;expected[35]=8;expected[36]=1;expected[37]=2;expected[38]=5;
    expected[40]=1;expected[41]=2;expected[42]=3;expected[43]=4;
    expected[44]=5;expected[45]=6;expected[46]=7;expected[47]=8;
}
static uvc_stream_ctrl_t control(uint32_t interval) {
    uvc_stream_ctrl_t c={0};
    c.bmHint=1;c.bFormatIndex=2;c.bFrameIndex=4;c.dwFrameInterval=interval;
    c.wKeyFrameRate=11;c.wPFrameRate=12;c.wCompQuality=13;c.wCompWindowSize=14;c.wDelay=15;
    c.dwMaxVideoFrameSize=1843200;c.dwMaxPayloadTransferSize=16384;c.dwClockFrequency=48000000;
    c.bmFramingInfo=3;c.bPreferedVersion=1;c.bMinVersion=1;c.bMaxVersion=1;
    c.bUsage=4;c.bBitDepthLuma=8;c.bmSettings=1;c.bMaxNumberOfRefFramesPlus1=2;c.bmRateControlModes=5;
    c.bmLayoutPerStream=UINT64_C(0x0807060504030201);c.bInterfaceNumber=3;
    return c;
}
int main(void) {
    synthetic_device_info info={0};info.ctrl_if.dwClockFrequency=48000000;
    uvc_device_handle_t dev={.info=&info};
    // Nominal 100ns intervals: 12.5, 15, 24, 25, 30, 50, 60 fps, rounded to nearest unit.
    const uint32_t intervals[]={800000,666667,416667,400000,333333,200000,166667};
    const struct {uint16_t version; int bytes;} versions[]={{0x0100,26},{0x0110,34},{0x0150,48}};
    for(unsigned i=0;i<sizeof(versions)/sizeof(*versions);i++) {
        info.ctrl_if.bcdUVC=versions[i].version;expected_len=versions[i].bytes;
        for(unsigned j=0;j<sizeof(intervals)/sizeof(*intervals);j++) {
            uint32_t interval=intervals[j];fixture(interval);uvc_stream_ctrl_t c=control(interval);
            expected_req=UVC_SET_CUR;expected_probe=1;scripted_result=expected_len;
            assert(uvc_query_stream_ctrl(&dev,&c,1,UVC_SET_CUR)==UVC_SUCCESS);
            expected_req=UVC_GET_CUR;unsigned old=fixups;
            memset(&c,0,sizeof c);c.bInterfaceNumber=3;
            assert(uvc_query_stream_ctrl(&dev,&c,1,UVC_GET_CUR)==UVC_SUCCESS);
            assert(fixups==old+1 && c.bmHint==1 && c.bFormatIndex==2 && c.bFrameIndex==4);
            assert(c.dwFrameInterval==interval && c.dwMaxVideoFrameSize==1843200 && c.dwMaxPayloadTransferSize==16384);
            assert(c.wKeyFrameRate==11 && c.wPFrameRate==12 && c.wCompQuality==13 && c.wCompWindowSize==14 && c.wDelay==15);
            assert(c.dwClockFrequency==48000000);
            if(expected_len>=34) assert(c.bmFramingInfo==3 && c.bPreferedVersion==1 && c.bMinVersion==1 && c.bMaxVersion==1);
            if(expected_len==48) assert(c.bUsage==4 && c.bBitDepthLuma==8 && c.bmSettings==1 && c.bMaxNumberOfRefFramesPlus1==2 && c.bmRateControlModes==5 && c.bmLayoutPerStream==UINT64_C(0x0807060504030201));
            expected_req=UVC_SET_CUR;expected_probe=0;c=control(interval);
            assert(uvc_query_stream_ctrl(&dev,&c,0,UVC_SET_CUR)==UVC_SUCCESS);
        }
        for(int request=0;request<2;request++) {
            expected_req=request?UVC_GET_CUR:UVC_SET_CUR;expected_probe=1;fixture(333333);
            uvc_stream_ctrl_t c=control(333333);unsigned old=fixups;
            scripted_result=0;assert(uvc_query_stream_ctrl(&dev,&c,1,expected_req)==UVC_ERROR_OTHER);
            scripted_result=expected_len-1;assert(uvc_query_stream_ctrl(&dev,&c,1,expected_req)==UVC_ERROR_OTHER);
            scripted_result=-7;assert(uvc_query_stream_ctrl(&dev,&c,1,expected_req)==-7);
            assert(fixups==old && c.dwFrameInterval==333333);
        }
        printf("PASS UVC %04x %d-byte blocks: 7 nominal intervals, SET/GET/COMMIT, zero/short/error transfer rejection\n",versions[i].version,versions[i].bytes);
    }
    assert(calls==81);
    printf("PASS 63 exact wire transactions + 18 negative transport responses; descriptor fixup stubbed\n");
    return 0;
}
