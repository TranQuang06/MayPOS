#define CARD_HOST
#include "../../../TheRung_v3/card_core.h"
#define JOIN_(a,b) a##b
#define JOIN(a,b) JOIN_(a,b)
#define PEER(name) JOIN(name,CARD_ID)
static Card peer;
void PEER(peer_reset)(void) { card_init(&peer); }
void PEER(peer_tick)(uint16_t elapsed,uint8_t button) { card_tick(&peer,elapsed,button); }
int PEER(peer_request)(const uint8_t *request,uint8_t *reply) {
    if(!frame_valid(request))return 0;
    uint8_t result=card_command(&peer,request);card_reply(&peer,request,result,0,reply);return 1;
}
uint8_t PEER(peer_alarm)(void) { return peer.alarm; }
void PEER(peer_sequence)(uint32_t sequence) { peer.sequence=sequence; }
uint32_t PEER(peer_clock)(void) { return peer.now; }
