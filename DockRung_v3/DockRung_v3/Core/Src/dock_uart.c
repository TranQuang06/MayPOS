#include "dock_core.h"
#include <string.h>
#include <limits.h>
uint16_t dock_get16(const uint8_t *p) { return (uint16_t)(p[0]|((uint16_t)p[1]<<8)); }
uint32_t dock_get32(const uint8_t *p) { return dock_get16(p)|((uint32_t)dock_get16(p+2)<<16); }
void dock_put16(uint8_t *p,uint16_t n) { p[0]=(uint8_t)n;p[1]=(uint8_t)(n>>8); }
void dock_put32(uint8_t *p,uint32_t n) { dock_put16(p,(uint16_t)n);dock_put16(p+2,(uint16_t)(n>>16)); }
uint16_t dock_crc(const uint8_t *p,uint16_t n) {
    uint16_t crc=0xffffu;
    while(n--) { crc^=(uint16_t)*p++<<8; for(unsigned b=0;b<8;b++) crc=(uint16_t)((crc<<1)^((crc&0x8000u)?0x1021u:0)); }
    return crc;
}
uint16_t dock_frame(const char *body,uint8_t out[DOCK_UART_MAX]) {
    static const char hex[]="0123456789ABCDEF";
    size_t n=strlen(body);
    if(n>DOCK_UART_MAX-6)return 0;
    memcpy(out,body,n);uint16_t crc=dock_crc(out,(uint16_t)n);
    out[n++]='|';
    for(int shift=12;shift>=0;shift-=4)out[n++]=(uint8_t)hex[(crc>>shift)&15];
    out[n++]='\n';return (uint16_t)n;
}
static bool uuid(const char *s) {
    if(strlen(s)!=32)return false;
    for(unsigned i=0;i<32;i++)if(!((s[i]>='0'&&s[i]<='9')||(s[i]>='a'&&s[i]<='f')))return false;
    return true;
}
static bool number(const char *s,uint64_t *out) {
    uint64_t n=0;if(!*s)return false;
    for(;*s;s++) {
        if(*s<'0'||*s>'9'||n>((uint64_t)INT64_MAX-(unsigned)(*s-'0'))/10)return false;
        n=n*10+(unsigned)(*s-'0');
    }
    *out=n;return n!=0;
}
static void line(DockParser *p,Dock *d) {
    uint16_t n=p->used;if(n&&p->data[n-1]=='\r')--n;
    if(n<6||p->data[n-5]!='|')return;
    uint16_t crc=0;
    for(unsigned i=n-4;i<n;i++) {
        uint8_t c=p->data[i];
        if(!((c>='0'&&c<='9')||(c>='A'&&c<='F')))return;
        crc=(uint16_t)((crc<<4)|(c<='9'?c-'0':c-'A'+10));
    }
    if(crc!=dock_crc(p->data,(uint16_t)(n-5)))return;
    p->data[n-5]=0;
    char *f[6];unsigned fields=1;f[0]=(char *)p->data;bool overflow=false;
    for(unsigned i=0;i<n-5u;i++) {
        if(!p->data[i])return;
        if(p->data[i]=='|') {
            p->data[i]=0;if(fields==6)overflow=true;else f[fields++]=(char *)p->data+i+1;
        }
    }
    if(fields<2||strcmp(f[0],"CMD")||!uuid(f[1]))return;
    uint64_t order=0,card=0;uint8_t op=0;
    if(fields==5) {
        if(!strcmp(f[4],"CAP"))op=OP_CAP;
        else if(!strcmp(f[4],"CALL"))op=OP_CALL;
        else if(!strcmp(f[4],"STOP"))op=OP_STOP;
    }
    if(overflow||fields!=5||!number(f[2],&order)||!number(f[3],&card)||card>2||!op) {
        dock_bad_command(d,f[1]);return;
    }
    /* The installed bridge only forwards CAP/CALL/STOP. The backend reserves
     * this UUID namespace for HOME and requires the STM's HOME_DONE receipt. */
    const char *id=f[1];
    if(!strncmp(id,"444f434b",8)&&id[12]=='8'&&strchr("89ab",id[16])) {
        if(op!=OP_STOP||card!=1){dock_bad_command(d,id);return;}
        op=OP_HOME;
    }
    dock_command(d,f[1],order,(uint8_t)card,op);
}
void dock_parse_timeout(DockParser *p,uint32_t now) {
    if(p->used&&(uint32_t)(now-p->started)>=100u){p->used=0;p->dropping=true;}
}
void dock_parse(DockParser *p,Dock *d,uint8_t byte,uint32_t now) {
    d->now=now;dock_parse_timeout(p,now);
    if(byte=='\n') {
        if(!p->dropping)line(p,d);
        else dock_transport_fault(d);
        p->used=0;p->dropping=false;return;
    }
    if(p->dropping)return;
    if(!p->used)p->started=now;
    if(p->used==DOCK_UART_MAX-1){p->used=0;p->dropping=true;return;}
    p->data[p->used++]=byte;
}
