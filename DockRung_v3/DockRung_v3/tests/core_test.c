#include "dock_core.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
#define DECLARE_PEER(n) \
 void peer_reset##n(void);void peer_tick##n(uint16_t,uint8_t); \
 int peer_request##n(const uint8_t *,uint8_t *); \
 uint8_t peer_alarm##n(void);void peer_sequence##n(uint32_t)
DECLARE_PEER(1);DECLARE_PEER(2);
typedef struct {
    Dock dock;DockParser parser;uint32_t now;uint64_t order;
    bool present[2],buttons[2],card_button[2],missing[2],leds[2];
    bool pending,processed,drop_call,reset_call,reject_send;
    unsigned pulses[2],disables[2],rf_count,stats,acks,results,buzzes;
    uint16_t pwm[2];
    uint8_t request[32],reply[32],rf_log[512][32],radio_card;
    char ack[96],result[128],stat[256];
} Rig;
static bool send_frame(void *context,const uint8_t *p,uint16_t n) {
    Rig *r=context;if(r->reject_send)return false;
    assert(n>=6&&n<=256&&p[n-1]=='\n'&&p[n-6]=='|');
    char body[256];memcpy(body,p,n-6);body[n-6]=0;
    uint8_t reconstructed[256];assert(dock_frame(body,reconstructed)==n&&!memcmp(reconstructed,p,n));
    if(!strncmp(body,"ACK|",4)){++r->acks;snprintf(r->ack,sizeof r->ack,"%s",body);}
    else if(!strncmp(body,"RES|",4)){++r->results;snprintf(r->result,sizeof r->result,"%s",body);}
    else {assert(!strncmp(body,"STAT|",5));++r->stats;memcpy(r->stat,body,strlen(body)+1);}
    return true;
}
static bool radio_start(void *context,uint8_t card,const uint8_t *p) {
    Rig *r=context;assert(r->rf_count<512);memcpy(r->rf_log[r->rf_count++],p,32);
    memcpy(r->request,p,32);r->radio_card=card;r->pending=true;r->processed=false;return true;
}
static int radio_poll(void *context,uint8_t *reply) {
    Rig *r=context;if(!r->pending||r->missing[r->radio_card-1])return 0;
    if(!r->processed) {
        if(r->reset_call&&r->request[5]==1){if(r->radio_card==1)peer_reset1();else peer_reset2();}
        int valid=r->radio_card==1?peer_request1(r->request,r->reply):peer_request2(r->request,r->reply);
        assert(valid);r->processed=true;
    }
    if(r->drop_call&&r->request[5]==1)return 0;
    memcpy(reply,r->reply,32);r->pending=false;return 1;
}
static void servo(void *context,uint8_t card,uint16_t pulse) {
    Rig *r=context;assert(card==1||card==2);r->pwm[card-1]=pulse;
    if(pulse)++r->pulses[card-1];else ++r->disables[card-1];
}
static void led(void *context,uint8_t card,bool on) {((Rig *)context)->leds[card-1]=on;}
static void buzzer(void *context,bool on) {if(on)++((Rig *)context)->buzzes;}
static void advance(Rig *r,unsigned ms) {
    while(ms--) {
        ++r->now;peer_tick1(1,r->card_button[0]);peer_tick2(1,r->card_button[1]);
        dock_tick(&r->dock,r->now,r->present,r->buttons);
    }
}
static void initialize(Rig *r,bool calibrated,bool missing2) {
    memset(r,0,sizeof *r);peer_reset1();peer_reset2();r->present[0]=r->present[1]=true;
    r->missing[1]=missing2;
    /* Isolated native fixture only: production calibration header is untouched. */
    DockServoConfig c[2]={{calibrated,1100,1700,50,40,30},{calibrated,1200,1800,50,40,30}};
    DockIo io={send_frame,radio_start,radio_poll,servo,led,buzzer,r};
    dock_init(&r->dock,&io,c,0);advance(r,29);assert(r->stats==0);
    assert(r->pwm[0]==(calibrated?1100:0)&&!r->pwm[1]);
    advance(r,321);assert(r->stats&&r->dock.cards[0].link==L_UP&&r->leds[0]&&r->leds[1]);
    if(!missing2)assert(r->dock.cards[1].link==L_UP);
    assert(r->pulses[0]==(unsigned)calibrated&&r->pulses[1]==(unsigned)calibrated);
    assert(!r->pwm[0]&&!r->pwm[1]);
    r->pulses[0]=r->pulses[1]=0; /* Subsequent assertions count post-boot pulses. */
}
static void id_for(uint64_t order,char id[33]) {snprintf(id,33,"%032llx",(unsigned long long)order);}
static void feed(Rig *r,const uint8_t *p,unsigned n) {for(unsigned i=0;i<n;i++)dock_parse(&r->parser,&r->dock,p[i],r->now);}
static void body(Rig *r,const char *text) {uint8_t frame[256];unsigned n=dock_frame(text,frame);assert(n);feed(r,frame,n);}
static void command_at(Rig *r,uint64_t order,unsigned card,const char *op,char id[33]) {
    char text[128];id_for(order,id);
    if(!strcmp(op,"HOME")) {
        memcpy(id,"444f434b",8);id[12]='8';id[16]='8';op="STOP";
    }
    snprintf(text,sizeof text,"CMD|%s|%llu|%u|%s",id,(unsigned long long)order,card,op);body(r,text);
}
static void command(Rig *r,unsigned card,const char *op,char id[33]) {command_at(r,++r->order,card,op,id);}
static DockReceipt *receipt(Rig *r,const char *id) {
    for(unsigned i=0;i<DOCK_RECEIPTS;i++)if(r->dock.receipts[i].used&&!strcmp(r->dock.receipts[i].id,id))return &r->dock.receipts[i];
    assert(!"missing receipt");return 0;
}
static void expect(Rig *r,const char *id,unsigned result,unsigned reason) {
    DockReceipt *out=receipt(r,id);
    if(!out->final||out->result!=result||out->reason!=reason)
        fprintf(stderr,"receipt %s at %u: final=%u actual=%u/%s expected=%u/%s\n",id,r->now,
            out->final,out->result,dock_reason(out->reason),result,dock_reason((uint8_t)reason));
    assert(out->final&&out->result==result&&out->reason==reason);
    char text[128];static const char *const code[]={"DONE","FAILED","UNKNOWN"};
    snprintf(text,sizeof text,"RES|%s|%s|%s",id,code[result],dock_reason((uint8_t)reason));
    assert(!strcmp(text,r->result));
}
static unsigned taken_mask(Rig *r) {
    unsigned fields=1;for(const char *p=r->stat;*p;p++)if(*p=='|')++fields;
    assert(fields==14);
    const char *last=strrchr(r->stat,'|');assert(last&&last[1]>='0'&&last[1]<='3'&&!last[2]);
    return (unsigned)(last[1]-'0');
}
static void issue(Rig *r,char cap[33]) {
    command(r,1,"CAP",cap);assert(r->pulses[0]==1&&r->pwm[0]==1700);
    advance(r,5);r->present[0]=false;advance(r,120);
    if(r->reject_send)assert(receipt(r,cap)->final&&receipt(r,cap)->result==RES_DONE&&!receipt(r,cap)->reported);
    else expect(r,cap,RES_DONE,WHY_NONE);
    assert(r->pulses[0]==2&&!r->pwm[0]&&r->dock.servo_card==DOCK_NONE);
}
static void test_independent_auto_and_local(void) {
    Rig r;char id[33];initialize(&r,false,true);unsigned initial=r.rf_count;advance(&r,1100);
    assert(r.rf_count>initial&&r.dock.cards[0].link==L_UP&&r.dock.cards[1].link!=L_UP);
    command(&r,1,"CALL",id);advance(&r,10);expect(&r,id,RES_DONE,WHY_NONE);assert(peer_alarm1()&&!peer_alarm2());
    command(&r,1,"STOP",id);advance(&r,10);expect(&r,id,RES_DONE,WHY_NONE);assert(!peer_alarm1());
    dock_transport_fault(&r.dock);r.present[0]=false;r.buttons[0]=true;advance(&r,45);assert(peer_alarm1());
    unsigned calls=0;for(unsigned i=0;i<r.rf_count;i++)if(r.rf_log[i][5]==1)++calls;
    advance(&r,1100);unsigned held=0;for(unsigned i=0;i<r.rf_count;i++)if(r.rf_log[i][5]==1)++held;assert(calls==held);
    r.card_button[0]=true;advance(&r,1);assert(!peer_alarm1());
    r.buttons[0]=false;advance(&r,35);command(&r,1,"CALL",id);advance(&r,10);expect(&r,id,RES_FAILED,WHY_BUTTON);
    assert(!r.pulses[0]&&!r.pulses[1]);
}
static void test_cap_cycle_return_and_pin(void) {
    Rig r;char cap[33],id[33];initialize(&r,true,false);issue(&r,cap);
    unsigned pulses=r.pulses[0];command_at(&r,1,1,"CAP",id);
    assert(strstr(r.ack,"DUPLICATE"));expect(&r,cap,RES_DONE,WHY_NONE);assert(r.pulses[0]==pulses);
    command(&r,1,"CALL",id);advance(&r,10);assert(peer_alarm1());
    r.present[0]=true;advance(&r,40);assert(!strcmp(r.dock.cards[0].returned,cap)&&!peer_alarm1());
    assert(strstr(r.stat,cap));advance(&r,1100);assert(strstr(r.stat,cap));
    /* STAT/ACK and >cache-capacity unrelated receipts cannot evict last CAP. */
    for(unsigned i=0;i<24;i++){command(&r,2,"STOP",id);advance(&r,6);expect(&r,id,RES_DONE,WHY_NONE);}
    command_at(&r,1,1,"CAP",id);assert(strstr(r.ack,"DUPLICATE"));expect(&r,cap,RES_DONE,WHY_NONE);
    assert(r.pulses[0]==pulses&&receipt(&r,cap)->pinned);
    command(&r,1,"CAP",id);assert(r.pulses[0]==pulses+1&&!r.dock.cards[0].returned[0]);
}
static void test_cap_truth_and_busy(void) {
    Rig r;char id[33],other[33];initialize(&r,false,false);
    command(&r,1,"CAP",id);expect(&r,id,RES_FAILED,WHY_NOT_CALIBRATED);assert(!r.pulses[0]);
    initialize(&r,true,false);r.present[0]=false;advance(&r,1);command(&r,1,"CAP",id);
    expect(&r,id,RES_FAILED,WHY_NO_CARD);assert(!r.pulses[0]);
    initialize(&r,true,false);command(&r,1,"CAP",id);command(&r,2,"CAP",other);
    expect(&r,other,RES_FAILED,WHY_BUSY);assert(!r.pulses[1]);
    advance(&r,200);expect(&r,id,RES_DONE,WHY_NONE);assert(r.pulses[0]==2&&!r.pwm[0]);
    command_at(&r,1,1,"CAP",other);expect(&r,id,RES_DONE,WHY_NONE);assert(r.pulses[0]==2);
    /* A waiting human does not retain the global servo lock. */
    command(&r,2,"CAP",other);advance(&r,120);expect(&r,other,RES_DONE,WHY_NONE);
    assert(!r.pwm[1]&&!r.dock.cards[0].returned[0]&&!r.dock.cards[1].returned[0]);
}
static void test_waiting_pickup_and_return(void) {
    for(unsigned card=1;card<=2;card++) {
        Rig r;char cap[33],id[33];unsigned i=card-1;initialize(&r,true,false);
        unsigned results=r.results;command(&r,card,"CAP",cap);advance(&r,120);
        expect(&r,cap,RES_DONE,WHY_NONE);
        assert(r.results==results+1&&r.present[i]&&!r.pwm[i]&&r.pulses[i]==2);
        assert(!r.dock.cards[i].taken&&!r.dock.cards[i].returned[0]&&taken_mask(&r)==0);
        advance(&r,31001);
        assert(r.results==results+1&&r.pulses[i]==2&&r.dock.cards[i].fault==WHY_NONE);
        assert(r.dock.servo_card==DOCK_NONE&&!r.dock.cards[i].returned[0]);
        command_at(&r,1,card,"CAP",id);expect(&r,cap,RES_DONE,WHY_NONE);
        assert(strstr(r.ack,"DUPLICATE")&&r.pulses[i]==2);
        command(&r,card,"CALL",id);advance(&r,10);
        assert(card==1?peer_alarm1():peer_alarm2());
        /* A bounced removal is not pickup. */
        r.present[i]=false;advance(&r,20);r.present[i]=true;advance(&r,35);
        assert(!r.dock.cards[i].taken&&!r.dock.cards[i].returned[0]);
        r.present[i]=false;advance(&r,35);
        assert(r.dock.cards[i].taken&&taken_mask(&r)==(1u<<i));
        assert(!r.dock.cards[1-i].taken&&!r.dock.cards[1-i].returned[0]);
        r.present[i]=true;advance(&r,40);
        assert(!r.dock.cards[i].taken&&taken_mask(&r)==0&&!strcmp(r.dock.cards[i].returned,cap));
        assert(!(card==1?peer_alarm1():peer_alarm2()));
        /* Repeated unrelated insertions cannot revive pickup for a returned CAP. */
        r.present[i]=false;advance(&r,35);assert(!r.dock.cards[i].taken);
        r.present[i]=true;advance(&r,40);
        command(&r,card,"CAP",id);assert(!r.dock.cards[i].taken&&!r.dock.cards[i].returned[0]);
    }
}
static void test_return_during_cycle(void) {
    for(unsigned card=1;card<=2;card++) {
        Rig r;char cap[33],call[33];unsigned i=card-1;initialize(&r,true,false);
        command(&r,card,"CAP",cap);command(&r,card,"CALL",call);advance(&r,5);
        assert(card==1?peer_alarm1():peer_alarm2());
        r.present[i]=false;advance(&r,35);assert(r.dock.cards[i].taken);
        r.present[i]=true;advance(&r,35);
        assert(!(card==1?peer_alarm1():peer_alarm2()));
        assert(!receipt(&r,cap)->final&&r.dock.cards[i].taken&&!r.dock.cards[i].returned[0]);
        advance(&r,45);expect(&r,cap,RES_DONE,WHY_NONE);
        assert(!r.pwm[i]&&r.pulses[i]==2&&!r.dock.cards[i].taken);
        assert(!strcmp(r.dock.cards[i].returned,cap)&&taken_mask(&r)==0);
    }
}
static void test_insertion_without_cap_and_boot(void) {
    for(unsigned card=1;card<=2;card++) {
        Rig r;char id[33];unsigned i=card-1;initialize(&r,false,false);
        /* Held boot presence is one STOP edge, not a permanent CALL gate. */
        command(&r,1,"CALL",id);advance(&r,10);command(&r,2,"CALL",id);advance(&r,10);
        assert(peer_alarm1()&&peer_alarm2());
        r.present[i]=false;advance(&r,35);r.present[i]=true;advance(&r,40);
        assert(!(card==1?peer_alarm1():peer_alarm2()));
        assert(card==1?peer_alarm2():peer_alarm1());
        assert(!r.dock.cards[i].cap[0]&&!r.dock.cards[i].returned[0]&&taken_mask(&r)==0);
        command(&r,card,"CALL",id);advance(&r,10);
        assert(card==1?peer_alarm1():peer_alarm2());
        /* Reset STM only: both peers are still running and both slots boot LOW. */
        DockIo io=r.dock.io;DockServoConfig config[2];memcpy(config,r.dock.calibration,sizeof config);
        dock_init(&r.dock,&io,config,r.now);advance(&r,45);
        assert(!peer_alarm1()&&!peer_alarm2());
        assert(!r.dock.cards[0].cap[0]&&!r.dock.cards[1].cap[0]&&taken_mask(&r)==0);
        assert(!r.pulses[0]&&!r.pulses[1]);
    }
}
static void test_insertion_link_loss_and_supersede(void) {
    for(unsigned card=1;card<=2;card++) {
        Rig r;char id[33];unsigned i=card-1;initialize(&r,false,false);
        r.present[i]=false;advance(&r,35);command(&r,card,"CALL",id);advance(&r,10);
        assert(card==1?peer_alarm1():peer_alarm2());
        r.missing[i]=true;r.present[i]=true;unsigned requests=r.rf_count,buzzes=r.buzzes;advance(&r,3500);
        assert(r.dock.cards[i].internal_stop&&r.rf_count-requests<=16&&r.buzzes==buzzes);
        assert(card==1?peer_alarm1():peer_alarm2());
        r.missing[i]=false;advance(&r,1300);
        assert(!r.dock.cards[i].internal_stop&&!(card==1?peer_alarm1():peer_alarm2()));
        command(&r,card,"CALL",id);advance(&r,10);assert(card==1?peer_alarm1():peer_alarm2());
        /* Missing peer at boot must retain the same STOP intent. */
        DockIo io=r.dock.io;DockServoConfig config[2];memcpy(config,r.dock.calibration,sizeof config);
        r.missing[i]=true;dock_init(&r.dock,&io,config,r.now);advance(&r,1500);
        assert(r.dock.cards[i].internal_stop);r.missing[i]=false;advance(&r,1300);
        assert(!r.dock.cards[i].internal_stop&&!(card==1?peer_alarm1():peer_alarm2()));
        /* Insertion cancels an effected CALL and all of its remaining retries. */
        r.present[i]=false;advance(&r,35);r.drop_call=true;
        command(&r,card,"CALL",id);advance(&r,5);assert(card==1?peer_alarm1():peer_alarm2());
        r.present[i]=true;advance(&r,40);
        assert(receipt(&r,id)->final&&receipt(&r,id)->result==RES_UNKNOWN&&receipt(&r,id)->reason==WHY_SUPERSEDED);
        assert(!(card==1?peer_alarm1():peer_alarm2()));requests=r.rf_count;advance(&r,350);
        for(unsigned n=requests;n<r.rf_count;n++)assert(r.rf_log[n][5]!=1);
        assert(!r.dock.cards[i].cap[0]&&!r.pulses[0]&&!r.pulses[1]);
    }
}
static void test_stop_retry_and_order(void) {
    Rig r;char call[33],stop[33],id[33];initialize(&r,false,false);r.drop_call=true;
    command(&r,1,"CALL",call);advance(&r,5);assert(peer_alarm1());
    unsigned before=r.rf_count;command(&r,1,"STOP",stop);advance(&r,10);
    expect(&r,stop,RES_DONE,WHY_NONE);assert(!peer_alarm1());
    assert(receipt(&r,call)->result==RES_UNKNOWN&&receipt(&r,call)->reason==WHY_SUPERSEDED);
    for(unsigned i=before;i<r.rf_count;i++)assert(r.rf_log[i][5]!=1);
    command_at(&r,1,1,"CALL",id);assert(strstr(r.ack,"DUPLICATE"));assert(!peer_alarm1());
    /* An evicted/previously unseen old CALL is stopped by order, not cloud time. */
    r.order=100;command(&r,1,"STOP",stop);advance(&r,10);
    command_at(&r,50,1,"CALL",id);expect(&r,id,RES_FAILED,WHY_SUPERSEDED);
    initialize(&r,false,false);r.drop_call=true;unsigned first=r.rf_count;
    command(&r,1,"CALL",call);advance(&r,310);expect(&r,call,RES_UNKNOWN,WHY_RF_TIMEOUT);
    const uint8_t *original=0;unsigned attempts=0;
    for(unsigned i=first;i<r.rf_count;i++)if(r.rf_log[i][5]==1) {
        if(!original)original=r.rf_log[i];else assert(!memcmp(original,r.rf_log[i],32));++attempts;
    }
    assert(attempts==3&&peer_alarm1());
    r.drop_call=false;command(&r,1,"STOP",stop);advance(&r,10);assert(!peer_alarm1());
    before=r.rf_count;command_at(&r,1,1,"CALL",id);expect(&r,call,RES_UNKNOWN,WHY_RF_TIMEOUT);assert(r.rf_count==before);
}
static void test_seq32_resync_reset_and_no_replay(void) {
    Rig r;char id[33];initialize(&r,false,false);peer_sequence1(0x12345678u);
    command_at(&r,9007199254740993ULL,1,"CALL",id);advance(&r,10);expect(&r,id,RES_DONE,WHY_NONE);
    assert(r.dock.cards[0].counter==0x12345679u);
    unsigned last=r.rf_count-1;assert(r.rf_log[last][5]==1&&dock_get32(r.rf_log[last]+6)==0x12345679u);
    peer_sequence1(UINT32_MAX);command_at(&r,9007199254740994ULL,1,"STOP",id);advance(&r,10);
    expect(&r,id,RES_UNKNOWN,WHY_COUNTER_EXHAUSTED);assert(r.dock.cards[0].counter==UINT32_MAX);
    command_at(&r,9007199254740995ULL,2,"CALL",id);advance(&r,10);expect(&r,id,RES_DONE,WHY_NONE);assert(peer_alarm2());
    initialize(&r,false,false);r.reset_call=true;command(&r,1,"CALL",id);advance(&r,10);
    expect(&r,id,RES_UNKNOWN,WHY_MCU_RESET);
    unsigned requests=r.rf_count;advance(&r,310);assert(r.rf_count==requests);
    initialize(&r,true,false);issue(&r,id);unsigned pulses=r.pulses[0];
    DockIo io=r.dock.io;DockServoConfig config[2];memcpy(config,r.dock.calibration,sizeof config);
    dock_init(&r.dock,&io,config,r.now);memset(&r.parser,0,sizeof r.parser);advance(&r,40);
    assert(!r.dock.cards[0].cap[0]&&!r.dock.cards[0].returned[0]);
    assert(r.pulses[0]==pulses+1&&r.pwm[0]==config[0].rest_us);
    advance(&r,110);assert(!r.pwm[0]&&!r.pwm[1]);
}
static void test_uart_strict_resync_and_conflict(void) {
    Rig r;char id[33],text[160];initialize(&r,false,false);assert(dock_crc((const uint8_t *)"123456789",9)==0x29b1);
    id_for(1,id);snprintf(text,sizeof text,"CMD|%s|1|1|CALL",id);
    uint8_t frame[256];unsigned n=dock_frame(text,frame),acks=r.acks,requests=r.rf_count;
    frame[n-2]^=1;feed(&r,frame,n);assert(r.acks==acks&&r.rf_count==requests);frame[n-2]^=1;
    /* CRLF is accepted without including CR in CRC. */
    frame[n-1]='\r';frame[n]='\n';feed(&r,frame,n+1);advance(&r,10);expect(&r,id,RES_DONE,WHY_NONE);
    command_at(&r,1,2,"CALL",id);assert(strstr(r.ack,"REJECTED")&&strstr(r.result,"FAILED|BAD_FRAME"));
    assert(!peer_alarm2());
    id_for(2,id);snprintf(text,sizeof text,"CMD|%s|9223372036854775808|1|CALL",id);body(&r,text);
    assert(strstr(r.result,"FAILED|BAD_FRAME"));
    snprintf(text,sizeof text,"CMD|%s|2|1|BOGUS",id);body(&r,text);assert(strstr(r.ack,"REJECTED"));
    snprintf(text,sizeof text,"CMD|%s|2|1|CALL|extra|extra|extra",id);body(&r,text);assert(strstr(r.result,"BAD_FRAME"));
    acks=r.acks;snprintf(text,sizeof text,"CMD|XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX|2|1|CALL");body(&r,text);assert(r.acks==acks);
    for(unsigned i=0;i<300;i++)dock_parse(&r.parser,&r.dock,'x',r.now);
    n=dock_frame("CMD|00000000000000000000000000000003|3|2|CALL",frame);
    feed(&r,frame,n);assert(r.acks==acks&&!peer_alarm2());
    dock_parse(&r.parser,&r.dock,'C',r.now);r.now+=100;dock_parse_timeout(&r.parser,r.now);
    feed(&r,frame,n);assert(r.acks==acks&&!peer_alarm2());
    feed(&r,frame,n);advance(&r,10);assert(peer_alarm2());
    /* Positive signed-bigint maximum is kept as integer, never rounded float. */
    command_at(&r,INT64_MAX,2,"STOP",id);advance(&r,10);expect(&r,id,RES_DONE,WHY_NONE);
    assert(receipt(&r,id)->order==INT64_MAX);
}
static void test_pending_result_backpressure_and_wrap(void) {
    Rig r;char id[33];initialize(&r,true,false);r.reject_send=true;issue(&r,id);
    assert(!receipt(&r,id)->reported);unsigned pulses=r.pulses[0];r.reject_send=false;advance(&r,1);
    assert(receipt(&r,id)->reported&&r.pulses[0]==pulses);
    initialize(&r,true,false);r.now=0xfffffff0u;r.dock.now=r.now;
    for(unsigned i=0;i<2;i++){r.dock.cards[i].polled=r.now;r.dock.cards[i].rf_seen=r.now;}
    issue(&r,id);expect(&r,id,RES_DONE,WHY_NONE);
}
static void test_home_servos_and_clear_only_after_both(void) {
    Rig r;char id[33],cap[33],other[33];initialize(&r,true,false);
    command(&r,2,"CAP",cap);advance(&r,121);
    command(&r,1,"HOME",id);advance(&r,1);
    assert(r.pwm[0]==1100&&!r.pwm[1]&&!receipt(&r,id)->final);
    assert(!strcmp(r.dock.cards[1].cap,cap));
    command_at(&r,2,1,"HOME",other);assert(strstr(r.ack,"DUPLICATE"));
    command(&r,2,"CALL",other);expect(&r,other,RES_FAILED,WHY_BUSY);
    command(&r,1,"STOP",other);advance(&r,10);expect(&r,other,RES_DONE,WHY_NONE);
    advance(&r,60);assert(!r.pwm[0]&&r.pwm[1]==1200&&!receipt(&r,id)->final);
    advance(&r,70);expect(&r,id,RES_DONE,WHY_HOME_DONE);
    assert(!r.pwm[0]&&!r.pwm[1]&&!r.dock.cards[1].cap[0]&&!receipt(&r,cap)->pinned);
    command_at(&r,2,1,"HOME",other);expect(&r,id,RES_DONE,WHY_HOME_DONE);
    advance(&r,150);assert(r.pulses[0]==1&&r.pulses[1]==3);

    initialize(&r,false,false);command(&r,1,"HOME",id);
    expect(&r,id,RES_FAILED,WHY_NOT_CALIBRATED);
    initialize(&r,true,false);r.present[1]=false;advance(&r,1);command(&r,1,"HOME",id);
    expect(&r,id,RES_FAILED,WHY_NO_CARD);assert(!r.pulses[0]&&!r.pulses[1]);
    r.present[1]=true;advance(&r,40);command(&r,2,"CAP",cap);advance(&r,121);
    command(&r,1,"HOME",id);advance(&r,1);r.present[1]=false;advance(&r,90);
    expect(&r,id,RES_UNKNOWN,WHY_NO_CARD);
    assert(!r.pwm[0]&&!r.pwm[1]&&r.pulses[1]==2&&!strcmp(r.dock.cards[1].cap,cap));
}
static void test_home_envelope_is_not_an_ordinary_stop(void) {
    Rig r;char id[33];initialize(&r,true,false);
    unsigned requests=r.rf_count;
    body(&r,"CMD|444f434b000080008000000000000001|1|2|STOP");
    assert(strstr(r.result,"FAILED|BAD_FRAME")&&r.rf_count==requests);
    body(&r,"CMD|444f434b000080008000000000000001|1|1|CAP");
    assert(strstr(r.result,"FAILED|BAD_FRAME")&&!r.pulses[0]&&!r.pulses[1]);
    body(&r,"CMD|444f434b000080008000000000000001|1|1|HOME");
    assert(strstr(r.result,"FAILED|BAD_FRAME")&&!r.pulses[0]&&!r.pulses[1]);
    body(&r,"CMD|444f434b000040008000000000000001|1|1|STOP");advance(&r,10);
    expect(&r,"444f434b000040008000000000000001",RES_DONE,WHY_NONE);
    command_at(&r,2,1,"STOP",id);advance(&r,10);expect(&r,id,RES_DONE,WHY_NONE);
    assert(!r.pulses[0]&&!r.pulses[1]);
}
static void test_boot_home_empty_slots_with_one_uncalibrated(void) {
    Rig r;initialize(&r,true,false);
    r.present[0]=r.present[1]=false;
    DockIo io=r.dock.io;DockServoConfig config[2];memcpy(config,r.dock.calibration,sizeof config);
    config[1].calibrated=false;
    unsigned results=r.results;dock_init(&r.dock,&io,config,r.now);
    advance(&r,1);assert(r.pwm[0]==1100&&!r.pwm[1]);
    advance(&r,140);assert(!r.pwm[0]&&!r.pwm[1]&&r.pulses[0]==1&&!r.pulses[1]);
    assert(r.dock.cards[0].present==P_ABSENT&&r.dock.cards[1].present==P_ABSENT&&r.results==results);
}
int main(void) {
    test_independent_auto_and_local();test_cap_cycle_return_and_pin();test_cap_truth_and_busy();
    test_stop_retry_and_order();test_seq32_resync_reset_and_no_replay();test_uart_strict_resync_and_conflict();
    test_pending_result_backpressure_and_wrap();test_waiting_pickup_and_return();test_return_during_cycle();
    test_insertion_without_cap_and_boot();test_insertion_link_loss_and_supersede();
    test_home_servos_and_clear_only_after_both();
    test_home_envelope_is_not_an_ordinary_stop();
    test_boot_home_empty_slots_with_one_uncalibrated();
    puts("PASS ASCII2/RF4 ID1/ID2: startup/manual HOME, calibrated rest, guards/dedup; CAP, pickup/return, insertion STOP, RF retry/order/reset, strict UART and tick wrap");
    return 0;
}
