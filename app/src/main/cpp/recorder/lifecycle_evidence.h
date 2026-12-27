#ifndef PERFETTOLAB_LIFECYCLE_EVIDENCE_H
#define PERFETTOLAB_LIFECYCLE_EVIDENCE_H

/* Bound evidence extracted from correlated ConsumerPort frames. */
enum { LEGACY_MAX_BUFFERS = 8, LEGACY_MAX_EVENTS = 128 };
struct legacy_starts {
    unsigned seen;
    unsigned events;
    int all_started;
};
struct legacy_stats {
    uint64_t sizes[LEGACY_MAX_BUFFERS];
    unsigned count;
};

static int legacy_source(struct consumer_bytes row, struct legacy_starts *next) {
    struct consumer_bytes source={0}, payload;
    unsigned tag;
    uint64_t number, state=0;
    while (row.left) {
        if (consumer_field(&row,&tag,&number,&payload)) return -1;
        if ((tag>>3)==2) {
            if (tag!=18 || source.cursor || !payload.left) return consumer_error(EPROTO);
            source=payload;
        }
        if ((tag>>3)==3) {
            if (tag!=24 || state || (number!=1 && number!=2)) return consumer_error(EPROTO);
            state=number;
        }
    }
    if (!state || !source.left) return consumer_error(EPROTO);
    static const char *const required[]={"linux.ftrace","linux.process_stats",
        "android.surfaceflinger.frame","android.surfaceflinger.frametimeline","linux.sys_stats"};
    for (unsigned i=0;i<sizeof(required)/sizeof(required[0]);i++) {
        if (source.left==strlen(required[i]) && !memcmp(source.cursor,required[i],source.left)) {
            if (state==2) next->seen|=1u<<i;
            else next->seen&=~(1u<<i);
        }
    }
    return 0;
}

static int legacy_events(struct capture_reply reply, unsigned subscription,
                         struct legacy_starts *starts) {
    if (reply.id!=subscription || !reply.more) return consumer_error(EPROTO);
    struct legacy_starts next=*starts;
    if (next.events==LEGACY_MAX_EVENTS) return consumer_error(EOVERFLOW);
    next.events++;
    unsigned tag;
    uint64_t number;
    struct consumer_bytes changes, payload;
    if (consumer_field(&reply.body,&tag,&number,&changes) || tag!=10 || reply.body.left)
        return consumer_error(EPROTO);
    int aggregate_seen=0;
    while(changes.left) {
        if (consumer_field(&changes,&tag,&number,&payload)) return -1;
        if (tag==10) {
            if (legacy_source(payload,&next)) return -1;
        } else if (tag==16 && !aggregate_seen && number<=1) {
            aggregate_seen=1;
            next.all_started=(int)number;
        } else return consumer_error(EPROTO);
    }
    *starts=next;
    return 0;
}

static int legacy_geometry(struct capture_reply reply, unsigned request,
                           struct legacy_stats *out) {
    if (reply.id!=request || reply.more) return consumer_error(EPROTO);
    struct legacy_stats next={0};
    unsigned tag;
    uint64_t number;
    struct consumer_bytes stats,row,payload;
    if (consumer_field(&reply.body,&tag,&number,&stats) || tag!=10 || reply.body.left)
        return consumer_error(EPROTO);
    while (stats.left) {
        if (consumer_field(&stats,&tag,&number,&row)) return -1;
        if ((tag>>3)!=1) continue;
        if (tag!=10 || next.count==LEGACY_MAX_BUFFERS) return consumer_error(EPROTO);
        uint64_t size=0;
        while (row.left) {
            if (consumer_field(&row,&tag,&number,&payload)) return -1;
            if ((tag>>3)!=12) continue;
            if (tag!=96 || size || !number) return consumer_error(EPROTO);
            size=number;
        }
        if (!size) return consumer_error(EPROTO);
        next.sizes[next.count++]=size;
    }
    if (!next.count) return consumer_error(EPROTO);
    *out=next;
    return 0;
}

#endif
