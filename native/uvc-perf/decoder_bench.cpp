// SPDX-License-Identifier: MIT
// Isolated on-device microbenchmark against the exact bundled TurboJPEG ABI.
// Does not access cameras, accounts, microphones, files other than passed JPEGs, or network.
#include <turbojpeg.h>
#include <algorithm>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iostream>
#include <iterator>
#include <stdexcept>
#include <string>
#include <vector>

using Clock = std::chrono::steady_clock;
struct Decoder {
    tjhandle handle = nullptr;
    ~Decoder() { reset(); }
    void reset() { if (handle) tjDestroy(handle); handle = nullptr; }
    tjhandle get() {
        if (!handle) handle = tjInitDecompress();
        if (!handle) throw std::runtime_error("decoder init failed");
        return handle;
    }
};
struct Fixture { std::vector<unsigned char> jpeg; int width; int height; };
static bool decode(Decoder& decoder, const Fixture& f, unsigned char* out, int pitch=0) {
    tjhandle h = decoder.get();
    int w=0, height=0, subsamp=0, color=0;
    if (tjDecompressHeader3(h,f.jpeg.data(),f.jpeg.size(),&w,&height,&subsamp,&color) < 0 ||
        w!=f.width || height!=f.height ||
        tjDecompress2(h,f.jpeg.data(),f.jpeg.size(),out,w,pitch,height,TJPF_RGBX,0) < 0) {
        decoder.reset(); return false;
    }
    return true;
}
static Fixture load(const std::string& name) {
    std::ifstream in(name,std::ios::binary);
    if (!in) throw std::runtime_error("cannot read fixture");
    Fixture f{std::vector<unsigned char>(std::istreambuf_iterator<char>(in),{}),0,0};
    Decoder d; int s=0,c=0;
    if (tjDecompressHeader3(d.get(),f.jpeg.data(),f.jpeg.size(),&f.width,&f.height,&s,&c)<0
        || f.width<1 || f.height<1 || f.width>3840 || f.height>2160) throw std::runtime_error("invalid JPEG");
    return f;
}
static double ms(Clock::time_point a, Clock::time_point b) {
    return std::chrono::duration<double,std::milli>(b-a).count();
}
static double quantile(std::vector<double> sorted,double q) {
    std::sort(sorted.begin(),sorted.end());
    return sorted[static_cast<size_t>(q*(sorted.size()-1))];
}
static volatile unsigned char sink = 0;
static void consume(const std::vector<unsigned char>& pixels, size_t i) {
    sink ^= pixels[(i*4096)%pixels.size()];
}
int main(int argc,char** argv) {
    try {
        if (argc<2) throw std::runtime_error("pass one or more same-size JPEG fixtures");
        std::vector<Fixture> fixtures;
        for (int i=1;i<argc;i++) fixtures.push_back(load(argv[i]));
        const int w=fixtures[0].width, h=fixtures[0].height;
        for (auto& f:fixtures) if (f.width!=w || f.height!=h) throw std::runtime_error("mixed dimensions");
        std::vector<unsigned char> out(size_t(w)*h*4), baseline(out.size()), copied(out.size());
        Decoder shared;
        // Confirm visible RGB parity, then verify malformed input cannot poison later output.
        for (const auto& f:fixtures) {
            Decoder fresh;
            if(!decode(fresh,f,baseline.data()) || !decode(shared,f,out.data())) throw std::runtime_error("decode error");
            for(size_t i=0;i<out.size();i+=4)
                if (std::memcmp(&out[i],&baseline[i],3)!=0) throw std::runtime_error("RGB mismatch");
            // Direct-to-window-style pitched output must preserve the same pixels and row padding.
            const int pitch=w*4+64;
            std::vector<unsigned char> pitched(size_t(pitch)*h,0xA5);
            if (!decode(shared,f,pitched.data(),pitch)) throw std::runtime_error("pitched decode failed");
            for(int row=0;row<h;row++){
                for(int x=0;x<w;x++)
                    if(std::memcmp(&pitched[size_t(row)*pitch+x*4],&baseline[(size_t(row)*w+x)*4],3)!=0)
                        throw std::runtime_error("pitched RGB mismatch");
                for(int x=w*4;x<pitch;x++) if(pitched[size_t(row)*pitch+x]!=0xA5)
                    throw std::runtime_error("row padding overwrite");
            }
        }
        Fixture invalid{{0xFF,0xD8,0x00},w,h};
        if(decode(shared,invalid,out.data())) throw std::runtime_error("malformed JPEG accepted");
        if(!decode(shared,fixtures[0],out.data())) throw std::runtime_error("decoder failed after malformed input");
        // Warm both methods, interleave equal batches in ABBA order to reduce thermal/order bias.
        for(int i=0;i<12;i++){Decoder fresh; if(!decode(fresh,fixtures[i%fixtures.size()],out.data()) ||
          !decode(shared,fixtures[i%fixtures.size()],out.data())) throw std::runtime_error("warm-up failure");}
        std::vector<double> freshTimes,reuseTimes,copyTimes;
        for(bool reuse : {false,true,true,false,true,false,false,true}){
            for(int i=0;i<40;i++){
                const auto& f=fixtures[i%fixtures.size()];
                auto begin=Clock::now();
                if(reuse){if(!decode(shared,f,out.data())) throw std::runtime_error("reuse decode failed");}
                else { Decoder fresh; if(!decode(fresh,f,out.data())) throw std::runtime_error("fresh decode failed"); }
                auto end=Clock::now();
                (reuse?reuseTimes:freshTimes).push_back(ms(begin,end));
                consume(out,i);
                begin=Clock::now();
                std::memcpy(copied.data(),out.data(),out.size());
                end=Clock::now();
                copyTimes.push_back(ms(begin,end));
                consume(copied,i);
            }
        }
        std::cout<<"dimensions="<<w<<"x"<<h<<" fixture_count="<<fixtures.size()<<" trials_per_path="<<freshTimes.size()<<" rgb_parity=PASS malformed_recovery=PASS pitched_output=PASS\n";
        for (auto pair : {std::pair<const char*,const std::vector<double>*>("fresh", &freshTimes),{"reuse",&reuseTimes},{"rgb_copy",&copyTimes}})
            std::cout<<pair.first<<"_p50_ms="<<quantile(*pair.second,.50)<<" "<<pair.first<<"_p95_ms="<<quantile(*pair.second,.95)<<"\n";
        std::cout<<"fresh_over_reuse_p50="<<quantile(freshTimes,.50)/quantile(reuseTimes,.50)<<"\n";
        return 0;
    } catch(const std::exception& e) {
        std::cerr<<"benchmark failed: "<<e.what()<<"\n"; return 1;
    }
}
