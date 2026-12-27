package com.rdevzph.fpsmeter.capability;

/** Resolves current ConsumerPort observations. Durable capability hints cannot admit a session. */
public final class RecorderOwnership {
    public enum Visibility { UNKNOWN, OMITTED, UNAVAILABLE, AUTHORITATIVE }
    public enum Strategy { READ_ONLY, CONNECTION_REVIEW, EXACT_SESSION }

    private RecorderOwnership() {}

    public static Strategy resolve(boolean verifiedPeerObservation, boolean requiredMethodsAdvertised,
                                   Visibility visibility, long matchingProbeSessions) {
        if (!verifiedPeerObservation || !requiredMethodsAdvertised) return Strategy.READ_ONLY;
        if (visibility == Visibility.AUTHORITATIVE && matchingProbeSessions == 0) {
            return Strategy.EXACT_SESSION;
        }
        if ((visibility == Visibility.OMITTED || visibility == Visibility.UNAVAILABLE) && matchingProbeSessions == -1) {
            return Strategy.CONNECTION_REVIEW;
        }
        return Strategy.READ_ONLY;
    }
}
