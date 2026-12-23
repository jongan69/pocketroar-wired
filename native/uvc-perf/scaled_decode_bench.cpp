// SPDX-License-Identifier: MIT
// Tests a 3/4 JPEG IDCT-scale alternative for 1080p input -> 720p output.
// It is not used by the live pipeline. Compare final RGB quality separately.
#include <turbojpeg.h>
#include <algorithm>
#include <chrono>
#include <fstream>
#include <iostream>
#include <iterator>
#include <stdexcept>
#include <vector>
#include <cstdint>
using Clock=std::chrono::steady_clock;
struct Decoder {
    tjhandle h=tjInitDecompress();
    ~Decoder(){if(h)tjDestroy(h);}
};
static volatile unsigned char sink=0;
int main(int argc,char**argv){
    try {
        if(argc!=3)throw std::runtime_error("pass a 1080p JPEG and output prefix");
        std::ifstream in(argv[1],std::ios::binary);
        std::vector<unsigned char> jpeg(std::istreambuf_iterator<char>(in),{});
        Decoder decoder;
        if(!decoder.h)throw std::runtime_error("init failed");
        int w=0,h=0,c=0,s=0;
        if(tjDecompressHeader3(decoder.h,jpeg.data(),jpeg.size(),&w,&h,&s,&c)<0 || w!=1920 || h!=1080)
            throw std::runtime_error("expected exact 1080p JPEG");
        int count=0; auto factors=tjGetScalingFactors(&count);
        bool supported=false;
        for(int i=0;i<count;i++)if(factors[i].num==3&&factors[i].denom==4)supported=true;
        if(!supported)throw std::runtime_error("3/4 IDCT scaling unavailable");
        int sw=1440,sh=810;
        std::vector<unsigned char> full(size_t(w)*h*4),scaled(size_t(sw)*sh*4);
        std::vector<double> times[2];
        for(int batch : {0,1,1,0,1,0,0,1}) {
            for(int i=0;i<40;i++){
                auto& out=batch?scaled:full; int width=batch?sw:w; int height=batch?sh:h;
                auto a=Clock::now();
                int aw,ah,as,ac;
                if(tjDecompressHeader3(decoder.h,jpeg.data(),jpeg.size(),&aw,&ah,&as,&ac)<0 || aw!=w || ah!=h ||
                   tjDecompress2(decoder.h,jpeg.data(),jpeg.size(),out.data(),width,0,height,TJPF_RGBX,0)<0)
                    throw std::runtime_error("decode failed");
                auto b=Clock::now();
                times[batch].push_back(std::chrono::duration<double,std::milli>(b-a).count());sink^=out[i*4096];
            }
        }
        for(int i=0;i<2;i++){auto& t=times[i];std::sort(t.begin(),t.end());std::cout<<(i?"scaled":"full")<<"_p50_ms="<<t[(t.size()-1)/2]<<" p95="<<t[static_cast<size_t>((t.size()-1)*.95)]<<"\n";}
        for(int i=0;i<2;i++){
            const auto& out=i?scaled:full;
            std::ofstream file(std::string(argv[2])+(i?"-scaled.rgbx":"-full.rgbx"),std::ios::binary);
            file.write(reinterpret_cast<const char*>(out.data()),out.size());
            if(!file)throw std::runtime_error("output write failed");
        }
        return 0;
    }catch(const std::exception&e){std::cerr<<e.what()<<"\n";return 1;}
}
