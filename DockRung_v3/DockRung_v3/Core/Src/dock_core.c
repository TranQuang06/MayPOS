#include "dock_core.h"
#include <string.h>
enum { W_NONE, W_CALL_STATUS, W_CALL, W_STOP_STATUS, W_STOP, W_POLL };
static bool due(uint32_t now,uint32_t at,uint32_t delay) {return (uint32_t)(now-at)>=delay;}
const char *dock_reason(uint8_t reason) {
    static const char *const names[]={"NONE","NO_CARD","BUSY","NOT_CALIBRATED",
        "RF_TIMEOUT","RF_STALE","RF_FAULT","BUTTON_HELD",
        "UART_TIMEOUT","EXPIRED","BAD_FRAME","SUPERSEDED","MCU_RESET","RF_FAULT","HOME_DONE"};
    return reason<sizeof names/sizeof names[0]?names[reason]:"BAD_FRAME";
}
/* No printf family: newlib-nano pulls allocator-backed stdio into snprintf.
 * Every byte here is bounded, and decimal formatting is uint32-only. */
typedef struct {char body[DOCK_UART_MAX-5];uint16_t used;bool valid;} DockLine;
static void append(DockLine *line,const char *text) {
    while(*text) {
        if(line->used==sizeof line->body-1){line->valid=false;return;}
        line->body[line->used++]=*text++;
    }
    line->body[line->used]=0;
}
static void line_init(DockLine *line,const char *prefix) {
    line->used=0;line->valid=true;append(line,prefix);
}
static void field(DockLine *line,const char *text) {append(line,"|");append(line,text);}
static void decimal(DockLine *line,uint32_t value) {
    char digits[11];unsigned end=10;digits[end]=0;
    do {digits[--end]=(char)('0'+value%10);value/=10;}while(value);
    field(line,digits+end);
}
static bool send_body(Dock *d,const char *body) {
    uint8_t frame[DOCK_UART_MAX];uint16_t n=dock_frame(body,frame);
    return n&&d->io.send(d->io.context,frame,n);
}
static void ack(Dock *d,const char *id,const char *code) {
    DockLine line;line_init(&line,"ACK");field(&line,id);field(&line,code);
    if(line.valid)send_body(d,line.body);
}
static bool result_send(Dock *d,const char *id,uint8_t result,uint8_t reason) {
    static const char *const results[]={"DONE","FAILED","UNKNOWN"};
    DockLine line;line_init(&line,"RES");field(&line,id);field(&line,results[result]);field(&line,dock_reason(reason));
    return line.valid&&send_body(d,line.body);
}
static void buzz(Dock *d,bool success) {
    d->buzz_edges=success?1:5;d->buzz_on=true;d->buzz_at=d->now;
    d->io.buzzer(d->io.context,true);
}
static void finish(Dock *d,uint8_t index,uint8_t result,uint8_t reason) {
    if(index==DOCK_NONE)return;
    DockReceipt *r=&d->receipts[index];if(r->final)return;
    r->final=true;r->result=result;r->reason=reason;
    r->reported=result_send(d,r->id,result,reason);d->stat_dirty=true;
    if(r->op==OP_CAP&&result==RES_DONE)buzz(d,true);
    else if(result!=RES_DONE)buzz(d,false);
}
void dock_bad_command(Dock *d,const char *id) {
    ack(d,id,"REJECTED");result_send(d,id,RES_FAILED,WHY_BAD_FRAME);
}
void dock_transport_fault(Dock *d) {
    d->transport_fault=true;d->stat_dirty=true;
    for(unsigned i=0;i<2;i++)d->cards[i].fault=WHY_UART_TIMEOUT;
}
static bool servo_valid(const DockServoConfig *s) {
    uint64_t cycle=(uint64_t)s->hold_ms+s->retract_ms+s->settle_ms;
    return s->calibrated&&s->rest_us>0&&s->rest_us<20000&&s->push_us>0&&s->push_us<20000&&
        s->rest_us!=s->push_us&&s->hold_ms&&s->retract_ms&&s->settle_ms&&cycle<29000;
}
void dock_init(Dock *d,const DockIo *io,const DockServoConfig *config,uint32_t now) {
    memset(d,0,sizeof *d);d->io=*io;memcpy(d->calibration,config,sizeof d->calibration);
    d->now=now;d->boot_at=now;d->servo_card=DOCK_NONE;d->rf_card=DOCK_NONE;d->stat_dirty=true;
    d->io.buzzer(d->io.context,false);
    for(unsigned i=0;i<2;i++) {
        DockCard *c=&d->cards[i];c->active=c->cap_receipt=DOCK_NONE;
        c->polled=now-1000;c->sensor.changed=c->button.changed=now;
        d->io.servo(d->io.context,(uint8_t)(i+1),0);d->io.led(d->io.context,(uint8_t)(i+1),false);
    }
    d->home_receipt=DOCK_NONE;
    for(unsigned i=0;i<2;i++)
        if(servo_valid(&d->calibration[i]))d->home_mask|=(uint8_t)(1u<<i);
}
static uint8_t receipt_new(Dock *d) {
    for(unsigned j=0;j<DOCK_RECEIPTS;j++) {
        uint8_t i=(uint8_t)((d->receipt_next+j)%DOCK_RECEIPTS);DockReceipt *r=&d->receipts[i];
        if(r->used&&(!r->final||r->pinned||!r->reported))continue;
        memset(r,0,sizeof *r);r->used=true;d->receipt_next=(uint8_t)((i+1)%DOCK_RECEIPTS);return i;
    }
    return DOCK_NONE;
}
static void cancel_call(Dock *d,unsigned i) {
    DockCard *c=&d->cards[i];
    if(c->work!=W_CALL_STATUS&&c->work!=W_CALL)return;
    bool effected=d->rf_busy&&d->rf_card==i&&d->rf_work==W_CALL;
    if(d->rf_busy&&d->rf_card==i)d->rf_busy=false;
    finish(d,c->active,effected?RES_UNKNOWN:RES_FAILED,WHY_SUPERSEDED);
    c->active=DOCK_NONE;c->work=W_NONE;
}
static void request_stop(Dock *d,unsigned i) {
    DockCard *c=&d->cards[i];cancel_call(d,i);
    if(c->work!=W_STOP&&c->work!=W_STOP_STATUS)c->work=W_STOP_STATUS;
}
static uint8_t home_check(const Dock *d) {
    for(unsigned i=0;i<2;i++) {
        const DockCard *c=&d->cards[i];
        if(c->present!=P_PRESENT||!c->sensor.raw||!c->sensor.stable)return WHY_NO_CARD;
        if(c->link!=L_UP||due(d->now,c->rf_seen,3001))return WHY_RF_STALE;
        if(c->alarm!=A_STOPPED||c->fault==WHY_RF_FAULT)return WHY_RF_FAULT;
        if(c->work==W_CALL_STATUS||c->work==W_CALL)return WHY_BUSY;
    }
    return WHY_NONE;
}
void dock_command(Dock *d,const char *id,uint64_t order,uint8_t card,uint8_t op) {
    if(strlen(id)!=32||!order||order>INT64_MAX||card<1||card>2||op<OP_CAP||op>OP_HOME||
       (op==OP_HOME&&card!=1)) {
        dock_bad_command(d,id);return;
    }
    for(unsigned i=0;i<DOCK_RECEIPTS;i++) {
        DockReceipt *r=&d->receipts[i];if(!r->used||strcmp(r->id,id))continue;
        if(r->order!=order||r->card!=card||r->op!=op){dock_bad_command(d,id);return;}
        ack(d,id,"DUPLICATE");if(r->final)r->reported=result_send(d,id,r->result,r->reason);return;
    }
    uint8_t index=receipt_new(d);
    if(index==DOCK_NONE){ack(d,id,"REJECTED");result_send(d,id,RES_FAILED,WHY_BUSY);buzz(d,false);return;}
    DockReceipt *r=&d->receipts[index];memcpy(r->id,id,33);r->order=order;r->card=card;r->op=op;
    DockCard *c=&d->cards[card-1];uint8_t why=WHY_NONE;
    if(order<=c->last_order||(op==OP_CALL&&order<=c->stop_order))why=WHY_SUPERSEDED;
    else {
        c->last_order=order;if(op==OP_STOP)c->stop_order=order;
        if(d->home_mask&&op!=OP_STOP)why=WHY_BUSY;
        else if(op==OP_HOME) {
            const DockServoConfig *a=&d->calibration[0],*b=&d->calibration[1];
            if(d->servo_card!=DOCK_NONE)why=WHY_BUSY;
            else if(!servo_valid(a)||!servo_valid(b)||
                    (uint64_t)a->retract_ms+a->settle_ms+b->retract_ms+b->settle_ms>=29000)
                why=WHY_NOT_CALIBRATED;
            else why=home_check(d);
        } else if(op==OP_CAP) {
            if(d->servo_card!=DOCK_NONE)why=WHY_BUSY;
            else if(c->present!=P_PRESENT||!c->sensor.raw||!c->sensor.stable)why=WHY_NO_CARD;
            else if(!servo_valid(&d->calibration[card-1]))why=WHY_NOT_CALIBRATED;
            else if(c->link!=L_UP||due(d->now,c->rf_seen,3001))why=WHY_RF_STALE;
            else if(c->alarm!=A_STOPPED||c->fault==WHY_RF_FAULT)why=WHY_RF_FAULT;
            else if(c->work)why=WHY_BUSY;
        } else if(op==OP_CALL) {
            if(c->work||c->internal_stop)why=WHY_BUSY;
        } else if(c->work==W_STOP_STATUS||c->work==W_STOP)why=WHY_BUSY;
    }
    if(why){ack(d,id,"REJECTED");finish(d,index,RES_FAILED,why);return;}
    ack(d,id,"ACCEPTED");
    if(op==OP_HOME) {
        d->home_mask=3;d->home_receipt=index;d->home_failure=WHY_NONE;
    } else if(op==OP_CAP) {
        if(c->cap_receipt!=DOCK_NONE)d->receipts[c->cap_receipt].pinned=false;
        c->cap_receipt=index;r->pinned=true;memcpy(c->cap,id,33);c->returned[0]=0;
        c->taken=false;c->servo_started=d->now;
        c->servo=S_HOLD;d->servo_card=(uint8_t)(card-1);c->fault=WHY_NONE;
        d->io.servo(d->io.context,card,d->calibration[card-1].push_us);
    } else {
        if(op==OP_STOP)request_stop(d,card-1);
        c->active=index;c->work=op==OP_CALL?W_CALL_STATUS:W_STOP_STATUS;
    }
    d->stat_dirty=true;
}
static void work_failed(Dock *d,unsigned i,uint8_t work,uint8_t reason) {
    DockCard *c=&d->cards[i];c->fault=reason;
    if(!c->rf_known||reason!=WHY_RF_TIMEOUT||due(d->now,c->rf_seen,3001)) {
        c->link=L_DOWN;c->alarm=A_UNKNOWN;
    }
    c->polled=d->now;d->stat_dirty=true;
    if(work==W_POLL)return;
    finish(d,c->active,RES_UNKNOWN,reason);
    if(c->active==DOCK_NONE&&!c->internal_stop)buzz(d,false);
    c->active=DOCK_NONE;c->work=W_NONE;
}
static bool reply_valid(Dock *d,const uint8_t *p) {
    if(p[0]!=0x42||p[1]!=0x5a||p[2]!=4||p[3]!=2||p[4]!=d->rf_card+1||
        p[5]!=d->rf_request[5]||dock_get32(p+6)!=dock_get32(d->rf_request+6)||
        p[10]>7||p[11]>1||p[12]>1||p[13]>3||dock_get32(p+18)>30000)return false;
    for(unsigned i=26;i<32;i++)if(p[i])return false;
    return true;
}
static void rf_complete(Dock *d,const uint8_t *p) {
    unsigned i=d->rf_card;DockCard *c=&d->cards[i];uint8_t work=d->rf_work,result=p[10];
    uint32_t clock=dock_get32(p+22),watermark=dock_get32(p+14);
    bool reset=c->rf_known&&((int32_t)(clock-c->rf_clock)<0||watermark<c->watermark);
    d->rf_busy=false;c->rf_known=true;c->rf_clock=clock;c->watermark=watermark;
    c->rf_seen=d->now;c->polled=d->now;c->link=L_UP;
    c->alarm=p[11]?A_RUNNING:A_STOPPED;c->fault=p[13]?WHY_RF_FAULT:WHY_NONE;
    if(watermark>c->counter)c->counter=watermark;
    d->stat_dirty=true;
    if(reset&&work==W_CALL){work_failed(d,i,work,WHY_MCU_RESET);return;}
    if(p[13]||result==7){work_failed(d,i,work,WHY_RF_FAULT);return;}
    if(work==W_POLL) {
        /* Delayed-link insertion STOP uses disposable background STATUS,
         * not repeated blocking STOP transactions against an absent peer. */
        if(c->alarm==A_STOPPED)c->internal_stop=false;
        else if(c->internal_stop)request_stop(d,i);
        return;
    }
    if(work==W_CALL_STATUS||work==W_STOP_STATUS) {
        if(result!=0){work_failed(d,i,work,WHY_RF_STALE);return;}
        if(c->counter==UINT32_MAX){work_failed(d,i,work,WHY_COUNTER_EXHAUSTED);return;}
        c->work=work==W_CALL_STATUS?W_CALL:W_STOP;return;
    }
    uint8_t status=RES_UNKNOWN,reason=WHY_RF_STALE;
    if((work==W_CALL&&(result==1||result==2))||(work==W_STOP&&result==3)){status=RES_DONE;reason=WHY_NONE;}
    else if(result==5){status=RES_FAILED;reason=WHY_BUTTON;}
    else if(result==6){status=RES_FAILED;reason=WHY_BAD_FRAME;}
    finish(d,c->active,status,reason);
    if(c->active==DOCK_NONE&&!c->internal_stop&&status!=RES_DONE)buzz(d,false);
    c->active=DOCK_NONE;c->work=W_NONE;
    if(work==W_STOP&&status==RES_DONE&&c->alarm==A_STOPPED)c->internal_stop=false;
}
static void rf_start(Dock *d,unsigned i,uint8_t work) {
    DockCard *c=&d->cards[i];uint8_t *p=d->rf_request;
    memset(p,0,32);p[0]=0x42;p[1]=0x5a;p[2]=4;p[3]=1;p[4]=(uint8_t)(i+1);
    if(work==W_CALL||work==W_STOP) {
        if(c->counter==UINT32_MAX){work_failed(d,i,work,WHY_COUNTER_EXHAUSTED);return;}
        p[5]=work==W_CALL?1:2;dock_put32(p+6,++c->counter);if(work==W_CALL)dock_put16(p+10,30000);
    }
    d->rf_card=(uint8_t)i;d->rf_work=work;d->rf_attempts=1;d->rf_started=d->now;d->rf_busy=true;
    if(!d->io.radio_start(d->io.context,(uint8_t)(i+1),p)){
        d->rf_busy=false;work_failed(d,i,work,WHY_RF_FAULT);
    }
}
static void radio_service(Dock *d) {
    /* Observational STATUS is disposable: an absent peer must not delay a
     * user's CALL/STOP (including local buttons and sensor return STOP). */
    if(d->rf_busy&&d->rf_work==W_POLL&&(d->cards[0].work||d->cards[1].work)) {
        d->cards[d->rf_card].polled=d->now;d->rf_busy=false;
    }
    if(d->rf_busy) {
        uint8_t reply[32];int got=d->io.radio_poll(d->io.context,reply);
        if(got>0&&reply_valid(d,reply))rf_complete(d,reply);
        else if(got<0||due(d->now,d->rf_started,100)) {
            if(got>=0&&d->rf_attempts<3) {
                ++d->rf_attempts;d->rf_started=d->now;
                if(!d->io.radio_start(d->io.context,(uint8_t)(d->rf_card+1),d->rf_request)) {
                    d->rf_busy=false;work_failed(d,d->rf_card,d->rf_work,WHY_RF_FAULT);
                }
            } else {d->rf_busy=false;work_failed(d,d->rf_card,d->rf_work,got<0?WHY_RF_FAULT:WHY_RF_TIMEOUT);}
        }
        if(d->rf_busy)return;
    }
    for(unsigned priority=0;priority<2;priority++)for(unsigned i=0;i<2;i++) {
        uint8_t work=d->cards[i].work;if(!work)continue;
        bool stop=work==W_STOP_STATUS||work==W_STOP;
        if(stop==(priority==0)){rf_start(d,i,work);return;}
    }
    for(unsigned step=0;step<2;step++) {
        unsigned i=(d->poll_next+step)%2;
        if(due(d->now,d->cards[i].polled,1000)){d->poll_next=(uint8_t)(1-i);rf_start(d,i,W_POLL);return;}
    }
}
static void return_if_ready(Dock *d,unsigned i) {
    DockCard *c=&d->cards[i];
    if(!c->taken||c->present!=P_PRESENT||!c->sensor.raw||!c->sensor.stable||
       !due(d->now,c->sensor.changed,30)||c->servo!=S_IDLE||d->servo_card==i)return;
    memcpy(c->returned,c->cap,33);c->taken=false;d->stat_dirty=true;buzz(d,true);
}
static void home_service(Dock *d) {
    if(d->home_receipt!=DOCK_NONE&&!d->home_failure)d->home_failure=home_check(d);
    if(d->servo_card!=DOCK_NONE) {
        unsigned i=d->servo_card;DockCard *c=&d->cards[i];
        const DockServoConfig *s=&d->calibration[i];
        if(!due(d->now,c->servo_started,s->retract_ms+s->settle_ms))return;
        d->io.servo(d->io.context,(uint8_t)(i+1),0);c->servo=S_IDLE;
        d->servo_card=DOCK_NONE;d->home_mask&=(uint8_t)~(1u<<i);d->stat_dirty=true;
    }
    if(d->home_mask&&!d->home_failure) {
        unsigned i=(d->home_mask&1u)?0u:1u;
        DockCard *c=&d->cards[i];
        d->servo_card=(uint8_t)i;c->servo=S_RETRACT;c->servo_started=d->now;
        d->io.servo(d->io.context,(uint8_t)(i+1),d->calibration[i].rest_us);
        d->stat_dirty=true;return;
    }
    d->home_mask=0;
    if(d->home_receipt==DOCK_NONE)return;
    if(!d->home_failure)for(unsigned i=0;i<2;i++) {
        DockCard *c=&d->cards[i];
        if(c->cap_receipt!=DOCK_NONE)d->receipts[c->cap_receipt].pinned=false;
        c->cap_receipt=DOCK_NONE;c->cap[0]=c->returned[0]=0;c->taken=false;
    }
    finish(d,d->home_receipt,d->home_failure?RES_UNKNOWN:RES_DONE,
           d->home_failure?d->home_failure:WHY_HOME_DONE);
    d->home_receipt=DOCK_NONE;
}
static void servo_service(Dock *d) {
    if(d->home_mask){home_service(d);return;}
    if(d->servo_card==DOCK_NONE)return;
    unsigned i=d->servo_card;DockCard *c=&d->cards[i];const DockServoConfig *s=&d->calibration[i];
    uint32_t age=d->now-c->servo_started;
    if(c->servo==S_HOLD&&age>=s->hold_ms) {
        d->io.servo(d->io.context,(uint8_t)(i+1),s->rest_us);c->servo=S_RETRACT;d->stat_dirty=true;
    }
    if(c->servo==S_RETRACT&&age>=s->hold_ms+s->retract_ms){c->servo=S_SETTLE;d->stat_dirty=true;}
    if(c->servo==S_SETTLE&&age>=s->hold_ms+s->retract_ms+s->settle_ms) {
        d->io.servo(d->io.context,(uint8_t)(i+1),0);c->servo=S_IDLE;d->stat_dirty=true;
        d->servo_card=DOCK_NONE;finish(d,c->cap_receipt,RES_DONE,WHY_NONE);
    }
}
static bool debounce(DockInput *in,bool low,uint32_t now) {
    if(in->raw!=low){in->raw=low;in->changed=now;}
    if((!in->known||in->stable!=in->raw)&&due(now,in->changed,30)) {
        in->stable=in->raw;in->known=true;return true;
    }
    return false;
}
static void sensor_changed(Dock *d,unsigned i) {
    DockCard *c=&d->cards[i];uint8_t previous=c->present;
    c->present=c->sensor.stable?P_PRESENT:P_ABSENT;d->stat_dirty=true;
    if(c->cap[0]&&strcmp(c->returned,c->cap)&&previous==P_PRESENT&&c->present==P_ABSENT)c->taken=true;
    if(c->present==P_PRESENT) {
        c->internal_stop=true;request_stop(d,i);
    }
}
static void stat(Dock *d) {
    unsigned present=0,rf=0,alarm=0,cal=0,taken=0;
    for(unsigned i=0;i<2;i++) {
        DockCard *c=&d->cards[i];
        if(c->present==P_PRESENT)present|=1u<<i;
        if(c->link==L_UP)rf|=1u<<i;
        if(c->alarm==A_RUNNING)alarm|=1u<<i;
        if(servo_valid(&d->calibration[i]))cal|=1u<<i;
        if(c->taken)taken|=1u<<i;
    }
    DockLine line;DockCard *a=&d->cards[0],*b=&d->cards[1];line_init(&line,"STAT");
    decimal(&line,d->now-d->boot_at);decimal(&line,present);decimal(&line,rf);decimal(&line,alarm);
    decimal(&line,d->servo_card==DOCK_NONE?0:(uint32_t)d->servo_card+1);decimal(&line,cal);
    field(&line,dock_reason(a->fault));field(&line,dock_reason(b->fault));
    field(&line,a->cap[0]?a->cap:"0");field(&line,b->cap[0]?b->cap:"0");
    field(&line,a->returned[0]?a->returned:"0");field(&line,b->returned[0]?b->returned:"0");
    decimal(&line,taken);
    if(line.valid&&send_body(d,line.body)){d->stat_dirty=false;d->last_stat=d->now;}
}
void dock_tick(Dock *d,uint32_t now,const bool sensor[2],const bool button[2]) {
    d->now=now;
    for(unsigned i=0;i<2;i++) {
        DockCard *c=&d->cards[i];
        if(debounce(&c->sensor,sensor[i],now))sensor_changed(d,i);
        if(debounce(&c->button,button[i],now)&&c->button.stable) {
            if(!d->home_mask&&!c->work&&!c->internal_stop){c->work=W_CALL_STATUS;c->active=DOCK_NONE;}
            else buzz(d,false);
        }
        if(c->link==L_UP&&due(now,c->rf_seen,3001)){c->link=L_DOWN;c->alarm=A_UNKNOWN;d->stat_dirty=true;}
        d->io.led(d->io.context,(uint8_t)(i+1),c->present==P_PRESENT);
    }
    servo_service(d);
    for(unsigned i=0;i<2;i++)return_if_ready(d,i);
    radio_service(d);
    for(unsigned i=0;i<DOCK_RECEIPTS;i++) {
        DockReceipt *r=&d->receipts[i];
        if(r->used&&r->final&&!r->reported){r->reported=result_send(d,r->id,r->result,r->reason);break;}
    }
    if(d->cards[0].sensor.known&&d->cards[1].sensor.known&&
        (d->stat_dirty||due(now,d->last_stat,1000)))stat(d);
    if(d->buzz_edges&&due(now,d->buzz_at,100)) {
        d->buzz_at=now;d->buzz_on=!d->buzz_on;--d->buzz_edges;
        d->io.buzzer(d->io.context,d->buzz_on);
    }
}
