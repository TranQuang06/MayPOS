#define CARD_HOST
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "../card_core.h"
static Card c;
static u8 p[32],saved[32],reply[32];
static void request(u8 op,u32 seq)
{
    memset(p,0,sizeof p);p[0]=0x42;p[1]=0x5a;p[2]=4;p[3]=1;p[4]=CARD_ID;p[5]=op;
    put32(p+6,seq);put16(p+10,op==OP_CALL?30000:0);
}
int main(void)
{
    unsigned i;
    card_init(&c);assert(!c.output&&!c.alarm&&c.sequence==0);
    card_tick(&c,20,0);request(OP_STATUS,0);
    assert(frame_valid(p)&&card_command(&c,p)==R_OK&&c.linked&&c.sequence==0);
    request(OP_CALL,1);assert(card_command(&c,p)==R_STARTED&&c.output);memcpy(saved,p,32);
    card_tick(&c,199,0);assert(c.output);
    card_tick(&c,1,0);assert(!c.output&&c.alarm);
    card_tick(&c,200,0);assert(c.output);
    assert(card_command(&c,saved)==R_STARTED&&c.alarm_age==400);
    request(OP_CALL,2);assert(card_command(&c,p)==R_RUNNING&&c.alarm_age==400);
    card_tick(&c,29599,0);assert(c.alarm);card_tick(&c,1,0);assert(!c.alarm&&!c.output);
    assert(card_command(&c,p)==R_RUNNING&&!c.alarm);
    assert(card_command(&c,saved)==R_STALE&&!c.alarm);
    request(OP_CALL,3);assert(card_command(&c,p)==R_STARTED);
    card_tick(&c,0,1);assert(!c.output&&!c.alarm);
    request(OP_CALL,4);assert(card_command(&c,p)==R_BUTTON&&c.sequence==4);
    card_tick(&c,0,0);card_tick(&c,19,0);assert(c.release_age==19);
    assert(card_command(&c,p)==R_BUTTON&&!c.alarm);
    card_tick(&c,1,0);assert(card_command(&c,p)==R_BUTTON&&!c.alarm);
    request(OP_CALL,5);assert(card_command(&c,p)==R_STARTED);
    request(OP_STOP,6);assert(card_command(&c,p)==R_STOPPED&&!c.output);
    request(OP_CALL,5);assert(card_command(&c,p)==R_STALE);
    request(OP_CALL,6);assert(card_command(&c,p)==R_ARGUMENT);
    request(OP_STATUS,0);assert(card_command(&c,p)==R_OK&&c.sequence==6);
    /* Every byte is the RF4 contract, including uint32 sequence and padding. */
    request(OP_CALL,0x12345678UL);assert(card_command(&c,p)==R_STARTED);
    card_reply(&c,p,R_STARTED,0,reply);
    assert(reply[0]==0x42&&reply[1]==0x5a&&reply[2]==4&&reply[3]==2&&reply[4]==CARD_ID);
    assert(reply[5]==OP_CALL&&get32(reply+6)==0x12345678UL&&reply[10]==R_STARTED);
    assert(reply[11]==1&&reply[12]==0&&reply[13]==0&&get32(reply+14)==c.sequence);
    assert(get32(reply+18)==30000&&get32(reply+22)==c.now);
    for(i=26;i<32;i++)assert(!reply[i]);
    p[31]=1;assert(card_command(&c,p)==R_ARGUMENT);p[31]=0;
    put16(p+10,29999);assert(card_command(&c,p)==R_ARGUMENT);put16(p+10,30000);
    p[4]=(u8)(3-CARD_ID);assert(!frame_valid(p));p[4]=CARD_ID;p[2]=3;assert(!frame_valid(p));
    request(OP_STOP,0xffffffffUL);assert(card_command(&c,p)==R_STOPPED&&c.sequence==0xffffffffUL);
    request(OP_CALL,1);assert(card_command(&c,p)==R_STALE&&!c.output);
    /* Link loss never extends/restarts the independent 30-second hard cap. */
    card_init(&c);card_tick(&c,20,0);c.now=0xfffffffau;
    request(OP_CALL,1);assert(card_command(&c,p)==R_STARTED);
    card_tick(&c,3000,0);assert(!c.linked&&c.alarm&&c.now==2994);
    card_tick(&c,27000,0);assert(!c.alarm&&!c.output);
    card_init(&c);assert(!c.output&&!c.alarm&&!c.sequence);
    request(OP_STATUS,0);assert(card_command(&c,p)==R_OK);
    puts("PASS RF4 fixed ID, exact offsets, seq32/dedup/stale/STOP, PD4 release, phase/hardcap, resetOFF");
    return 0;
}
