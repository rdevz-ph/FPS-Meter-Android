#ifndef PERFETTOLAB_CONSUMER_LIFECYCLE_H
#define PERFETTOLAB_CONSUMER_LIFECYCLE_H
#include "lifecycle_evidence.h"

/* Only an explicitly opted-in B2 caller can receive a sealed natural result. */
enum { L_CONTROL, L_CONNECTION, L_GLOBAL_ZERO };
enum { L_PREPARE=1, L_CAPABILITIES, L_IDLE, L_SUBSCRIBE, L_ENABLE,
       L_ACTIVE, L_TERMINAL, L_STOPPED, L_FREE, L_RELEASED, L_FINISHED };
enum { L_SENT=1, L_ENDED=2, L_CANCEL_ACK=4, L_FREE_ACK=8, L_EXACT_RELEASE=16,
       L_SOCKET_CLOSED=32, L_SOCKET_LIVE=64, L_SINK_SEALED=128 };
enum { L_SUCCESS, L_TOTAL, L_STARTED, L_VISIBLE, L_MATCH, L_ROWS };
struct lifecycle_state {
    int64_t total, started, visible, match;
    int result;
};
struct lifecycle_sample {
    struct lifecycle_state state;
    struct legacy_stats stats;
    int stats_result;
    int geometry;
};
struct lifecycle_run {
    int strict_legacy;
    int duration_ms,capacity;
    unsigned required;
    void (*active)(void *);
    struct lifecycle_sample phase[4];
    struct legacy_starts starts;
    struct legacy_stats expected;
    int flags, step, error, stop;
    unsigned next, subscription, enable, cancel;
    int64_t observed_session, capture_ms, bytes, begin;
    unsigned startup_seen;
    int startup_all;
    unsigned active_sources;
    int active_all;
};
struct lifecycle_peer {
    int fd;
    struct consumer_methods methods;
    const char *name;
    unsigned char *scratch;
    struct lifecycle_run *run;
    int *sealed_output; /* Optional transfer. Caller initializes to -1 and owns a returned fd. */
    struct lifecycle_peer *observer; /* optional review-only endpoint, never dispatches */
};

static void lifecycle_init(struct lifecycle_run *run) {
    *run=(struct lifecycle_run){.step=L_PREPARE,.required=3,.duration_ms=5000,.capacity=8388608,.next=2,.bytes=-1,.capture_ms=-1};
    for (unsigned i=0;i<4;i++) {
        run->phase[i].state=(struct lifecycle_state){-1,-1,-1,-1,-1};
        run->phase[i].stats_result=-1;
        run->phase[i].geometry=-1;
    }
}

static int lifecycle_geometry(struct consumer_bytes config, struct legacy_stats *out) {
    while (config.left) {
        unsigned tag;
        uint64_t n;
        struct consumer_bytes row,data;
        if (consumer_field(&config,&tag,&n,&row)) return -1;
        if (tag!=10) continue;
        if (out->count==LEGACY_MAX_BUFFERS) return consumer_error(EOVERFLOW);
        uint64_t size=0;
        while (row.left) {
            if (consumer_field(&row,&tag,&n,&data)) return -1;
            if (tag==8) {
                if (size || n==0 || n>(8*1024)) return consumer_error(EPROTO);
                size=n*1024;
            }
        }
        if (!size) return consumer_error(EPROTO);
        out->sizes[out->count++]=size;
    }
    return out->count?0:consumer_error(EPROTO);
}

static int lifecycle_same_geometry(const struct legacy_stats *a,const struct legacy_stats *b) {
    return a->count==b->count && !memcmp(a->sizes,b->sizes,a->count*sizeof(a->sizes[0]));
}

/* Consume only the known subscription and one outstanding EnableTracing terminal.
 * The caller correlates everything else to the single RPC it sent. */
static int lifecycle_frame(struct lifecycle_peer *peer,struct capture_reply *reply,int64_t deadline) {
    struct lifecycle_run *run=peer->run;
    int code=c_decode_frame(peer->fd,reply,deadline,peer->scratch,C_QUERY_PAYLOAD_MAX,UINT_MAX);
    if (code==-1) return -1;
    if (run->subscription && reply->id==run->subscription) {
        if (code || !(run->flags&L_SENT) || legacy_events(*reply,run->subscription,&run->starts))
            return consumer_error(EPROTO);
        return 1;
    }
    if (run->enable && reply->id==run->enable) {
        if (code || (run->flags&L_ENDED) || c_terminal_for(reply,run->enable))
            return consumer_error(EPROTO);
        run->capture_ms=consumer_now_ms()-run->begin;
        run->flags|=L_ENDED;
        return 1;
    }
    return code;
}

static int lifecycle_reply(struct lifecycle_peer *peer,unsigned id,struct capture_reply *reply,int64_t deadline) {
    for (unsigned i=0;i<16;i++) {
        int code=lifecycle_frame(peer,reply,deadline);
        if (code==1) continue;
        if (code==-1) return -1;
        if (reply->id!=id) return consumer_error(EPROTO);
        return code;
    }
    return consumer_error(EOVERFLOW);
}

static int lifecycle_state(struct lifecycle_peer *peer,struct lifecycle_state *out,int64_t deadline) {
    unsigned id=peer->run->next++;
    if (c_rpc(peer->fd,peer->methods,3,id,NULL,0,-1,deadline)) return -1;
    int64_t local[REVIEW_SIZE];
    for (int i=0;i<REVIEW_SIZE;i++) local[i]=-1;
    int64_t match=0;
    for (unsigned i=0;i<C_QUERY_PARTS;i++) {
        struct capture_reply reply;
        int code=lifecycle_reply(peer,id,&reply,deadline);
        if (code) return code==-1?-1:consumer_error(EREMOTEIO);
        unsigned tag;
        uint64_t n;
        struct consumer_bytes state,data;
        if (consumer_field(&reply.body,&tag,&n,&state) || tag!=10 || reply.body.left)
            return consumer_error(EPROTO);
        if (review_fields(state,3,local)) return -1;
        while (state.left) {
            if (consumer_field(&state,&tag,&n,&data)) return -1;
            if ((tag>>3)==6 && (tag!=50 || c_session(data,peer->name,&match)))
                return consumer_error(EPROTO);
        }
        if (!reply.more) {
            if (local[TOTAL]>=0 && local[STARTED]>local[TOTAL]) return consumer_error(EPROTO);
            if (peer->run && peer->run->strict_legacy && (match || local[VISIBLE]!=-1))
                return consumer_error(EPROTO);
            *out=(struct lifecycle_state){local[TOTAL],local[STARTED],local[VISIBLE],match,0};
            return 0;
        }
    }
    return consumer_error(EOVERFLOW);
}

static int lifecycle_sample(struct lifecycle_peer *peer,unsigned phase) {
    struct lifecycle_sample *out=&peer->run->phase[phase];
    if (lifecycle_state(peer,&out->state,consumer_now_ms()+450)) {
        out->state.result=errno;
        return -1;
    }
    unsigned id=peer->run->next++;
    int64_t deadline=consumer_now_ms()+450;
    if (c_rpc(peer->fd,peer->methods,6,id,NULL,0,-1,deadline)) {
        out->stats_result=errno;
        return -1;
    }
    struct capture_reply reply;
    int code=lifecycle_reply(peer,id,&reply,deadline);
    if (code==-1) {
        out->stats_result=errno;
        return -1;
    }
    out->stats_result=code;
    if (code) return 0; /* Correlated negative evidence only. */
    if (legacy_geometry(reply,id,&out->stats)) {
        out->stats_result=errno;
        return -1;
    }
    out->geometry=lifecycle_same_geometry(&out->stats,&peer->run->expected);
    return 0;
}

static int lifecycle_disable(struct lifecycle_peer *peer,int64_t deadline) {
    struct lifecycle_run *run=peer->run;
    run->cancel=run->next++;
    if (c_rpc(peer->fd,peer->methods,1,run->cancel,NULL,0,-1,deadline)) return -1;
    struct capture_reply reply;
    int code=lifecycle_reply(peer,run->cancel,&reply,deadline);
    if (code || reply.more || reply.body.left) return code==-1?-1:consumer_error(EPROTO);
    run->flags|=L_CANCEL_ACK;
    return 0;
}

static int lifecycle_wait(struct lifecycle_peer *peer,int64_t next) {
    if (consumer_wait(peer->fd,POLLIN,next)) {
        if (errno==ETIMEDOUT) return 0;
        return -1;
    }
    struct capture_reply reply;
    int code=lifecycle_frame(peer,&reply,consumer_now_ms()+200);
    return code==1?0:code==-1?-1:consumer_error(EPROTO);
}

static int lifecycle_wait_until(struct lifecycle_peer *peer,int64_t limit,capture_stop check,
                                void *monitor,int requested_stop) {
    struct lifecycle_run *run=peer->run;
    while (!(run->flags&L_ENDED)) {
        int64_t now=consumer_now_ms();
        int stop=check(monitor);
        if (stop || requested_stop || now>=limit) {
            run->stop=stop?stop:requested_stop?requested_stop:4;
            int64_t release_deadline=now+1000;
            if (lifecycle_disable(peer,release_deadline)) return -1;
            while (!(run->flags&L_ENDED)) {
                if (consumer_now_ms()>=release_deadline) return consumer_error(ETIMEDOUT);
                if (lifecycle_wait(peer,release_deadline)) return -1;
            }
            break;
        }
        if (lifecycle_wait(peer,now+100<limit?now+100:limit)) return -1;
    }
    return 0;
}

static int lifecycle_terminal_and_release(struct lifecycle_peer *peer,int64_t limit,
        capture_stop check,void *monitor,int scripted_cancel) {
    struct lifecycle_run *run=peer->run;
    int64_t warm=run->begin+1200;
    // Wait briefly for named starts. Missing startup evidence triggers scoped cleanup.
    while (!(run->flags&L_ENDED) && (run->starts.seen!=run->required || !run->starts.all_started) && consumer_now_ms()<warm) {
        int code=check(monitor);
        if (code) break; /* Recheck in the common termination loop. */
        if (lifecycle_wait(peer,consumer_now_ms()+100)) return -1;
    }
    // Snapshot partial activation before a scoped stop clears the event state.
    run->startup_seen=run->starts.seen;
    run->startup_all=run->starts.all_started;
    int starting=(run->flags&L_ENDED)==0 && run->starts.seen==run->required && run->starts.all_started;
    if (starting && !check(monitor)) {
        run->step=L_ACTIVE;
        if (lifecycle_sample(peer,1)) return -1;
        if (!(run->flags&L_ENDED)) {
            run->active_sources=run->starts.seen;
            run->active_all=run->starts.all_started;
            run->observed_session=run->phase[1].state.match;
            struct lifecycle_sample *sample=&run->phase[1];
            if (run->active && run->strict_legacy && run->active_sources==run->required &&
                run->active_all && sample->state.total==1 && sample->state.started==1 &&
                sample->stats_result==0 && sample->geometry==1 && !check(monitor))
                run->active(monitor);
        }
    }
    run->step=L_TERMINAL;
    if (lifecycle_wait_until(peer,limit,check,monitor,!starting?12:scripted_cancel?11:0)) return -1;
    run->step=L_STOPPED;
    if (lifecycle_sample(peer,2)) return -1;
    // The observer owns no session. Never let an observer failure skip owner FreeBuffers.
    if (peer->observer && lifecycle_sample(peer->observer,2))
        peer->observer->run->error=errno ? errno : EPROTO;
    run->step=L_FREE;
    unsigned id=run->next++;
    int64_t deadline=consumer_now_ms()+450;
    if (c_rpc(peer->fd,peer->methods,2,id,NULL,0,-1,deadline)) return -1;
    struct capture_reply reply;
    int code=lifecycle_reply(peer,id,&reply,deadline);
    if (code || reply.more || reply.body.left) return code==-1?-1:consumer_error(EPROTO);
    run->flags|=L_FREE_ACK;
    run->step=L_RELEASED;
    if (lifecycle_sample(peer,3)) return -1;
    if (peer->observer && !peer->observer->run->error && lifecycle_sample(peer->observer,3))
        peer->observer->run->error=errno ? errno : EPROTO;
    return 0;
}

static int lifecycle_sequence(struct lifecycle_peer *peer,int strategy,int scripted_cancel,
        const unsigned char *config,size_t length,int64_t cutoff,capture_stop check,void *monitor) {
    struct lifecycle_run *run=peer->run;
    run->step=L_CAPABILITIES;
    int64_t caps[REVIEW_SIZE];
    for (int i=0;i<REVIEW_SIZE;i++) caps[i]=-1;
    int result=review_call(peer->fd,peer->methods,5,run->next++,peer->scratch,consumer_now_ms()+450,caps);
    if (result || caps[HAS_CAPS]!=1 || (caps[EVENTS]&6)!=6 || caps[EVENTS]<0)
        return consumer_error(result>0?result:EPROTONOSUPPORT);
    run->step=L_IDLE;
    if (lifecycle_sample(peer,0)) return -1;
    struct lifecycle_state idle=run->phase[0].state;
    if (idle.total!=0 || idle.started!=0 || idle.match!=0 || run->phase[0].stats_result!=-4)
        return consumer_error(EBUSY);
    if (peer->sealed_output && (idle.visible!=-1 || strategy!=L_CONNECTION || !peer->observer))
        return consumer_error(EPROTONOSUPPORT);
    if ((strategy==L_CONTROL && idle.visible!=1) || (strategy!=L_CONTROL && idle.visible==1))
        return consumer_error(EPROTONOSUPPORT);
    int capacity=run->capacity;
    if ((run->duration_ms!=5000 && run->duration_ms!=30000 && run->duration_ms!=60000) ||
        !c_output_valid(config,length,run->duration_ms+600,capacity) ||
        lifecycle_geometry((struct consumer_bytes){config,length},&run->expected))
        return consumer_error(EINVAL);
    int writer=c_output_create(capacity);
    if (writer<0) return -1;
    int rc=-1;
    run->step=L_SUBSCRIBE;
    const unsigned char observe[]={8,1,8,2};
    run->subscription=run->next++;
    if (c_rpc(peer->fd,peer->methods,4,run->subscription,observe,sizeof(observe),-1,consumer_now_ms()+200))
        goto done;
    run->step=L_ENABLE;
    run->stop=check(monitor);
    run->begin=consumer_now_ms();
    if (run->stop || run->begin>=cutoff) { errno=ECANCELED; goto done; }
    unsigned char request[388],*tail=request;
    c_var(&tail,10); c_var(&tail,length); memcpy(tail,config,length);
    run->enable=run->next++;
    run->flags|=L_SENT;
    if (c_rpc(peer->fd,peer->methods,0,run->enable,request,(size_t)(tail-request)+length,writer,run->begin+250))
        goto done;
    if (lifecycle_terminal_and_release(peer,run->begin+run->duration_ms+600,check,monitor,scripted_cancel)) goto done;
    struct lifecycle_state after=run->phase[3].state;
    if (strategy==L_CONTROL && after.visible==1 && !after.match)
        run->flags|=L_EXACT_RELEASE;
    run->bytes=c_output_seal_and_measure(writer,capacity);
    if (run->bytes>0) run->flags|=L_SINK_SEALED;
    if (peer->sealed_output && strategy==L_CONNECTION && peer->observer &&
        !scripted_cancel && !run->stop && run->bytes>0 && run->bytes<capacity)
        *peer->sealed_output=fcntl(writer,F_DUPFD_CLOEXEC,0);
    run->step=L_FINISHED;
    rc=0;
done: {
        int saved=errno;
        if (close(writer) && rc==0) {
            saved=errno;
            rc=-1;
        }
        errno=saved;
    }
    return rc;
}

static int lifecycle_pattern(const struct lifecycle_run *run,int strategy) {
    if ((run->flags&(L_SENT|L_ENDED|L_FREE_ACK|L_SOCKET_LIVE|L_SOCKET_CLOSED))!=
        (L_SENT|L_ENDED|L_FREE_ACK|L_SOCKET_LIVE|L_SOCKET_CLOSED) ||
        run->active_sources!=run->required || !run->active_all || run->step!=L_FINISHED ||
        (run->stop && !(run->flags&L_CANCEL_ACK))) return 0;
    if (strategy==L_CONTROL)
        return (run->flags&L_EXACT_RELEASE)!=0 && run->observed_session>0;
    if (strategy==L_CONNECTION)
        return run->phase[1].geometry==1 && run->phase[2].geometry==1 && run->phase[3].stats_result==-4;
    return run->phase[1].state.total==1 && run->phase[1].state.started==1 &&
           run->phase[2].state.total==1 && run->phase[2].state.started==0 &&
           run->phase[3].state.total==0 && run->phase[3].state.started==0;
}
#endif
