package io.github.victoriaCat.callback_triage.status;

import java.util.*;

import static io.github.victoriaCat.callback_triage.status.PaymentStatus.*;

/**
 * Decides whether an incoming payment status may replace the stored one.
 * Order comes from the status, not from a timestamp.
 */
public final class StatusRules {

    private static final Map<PaymentStatus, Set<PaymentStatus>> MOVES = new EnumMap<>(PaymentStatus.class);

    static {
        MOVES.put(NEW, EnumSet.of(IN_PROGRESS, DECLINED, CANCELLED, TERMINATED));
        MOVES.put(IN_PROGRESS, EnumSet.of(AUTHORIZED, DECLINED, CANCELLED, TERMINATED));
        MOVES.put(AUTHORIZED, EnumSet.of(COMPLETED, VOIDED, CANCELLED, TERMINATED));
        MOVES.put(COMPLETED, EnumSet.of(PARTIALLY_REFUNDED, REFUNDED, CHARGED_BACK));
        MOVES.put(PARTIALLY_REFUNDED, EnumSet.of(PARTIALLY_REFUNDED, REFUNDED));
        MOVES.put(CHARGED_BACK, EnumSet.of(CHARGEBACK_RESOLVED));
        // DECLINED, VOIDED, REFUNDED, CHARGEBACK_RESOLVED, CANCELLED and TERMINATED are final.
    }

    private StatusRules() {
    }

    /**
     * @param stored   the status in {@code payments}, or null when nothing is stored yet
     * @param incoming the callback's status, never null
     * @return APPLIED, STALE or UNEXPECTED; never LOGGED or INVALID (see {@link Outcome})
     */
    public static Outcome classify(PaymentStatus stored, PaymentStatus incoming) {
        if (incoming == UNKNOWN || stored == UNKNOWN) {
            return Outcome.UNEXPECTED;
        }
        if (stored == null || stored == incoming || reachable(stored, incoming)) {
            return Outcome.APPLIED;
        }
        if (reachable(incoming, stored)) {
            return Outcome.STALE;
        }
        return Outcome.UNEXPECTED;
    }

    /**
     * True when {@code to} can be reached from {@code from} by following one or more moves forward.
     */
    static boolean reachable(PaymentStatus from, PaymentStatus to) {
        Set<PaymentStatus> seen = EnumSet.noneOf(PaymentStatus.class);
        var queue = new ArrayDeque<PaymentStatus>();
        queue.add(from);
        while (!queue.isEmpty()) {
            for (PaymentStatus next : MOVES.getOrDefault(queue.poll(), Set.of())) {
                if (next == to) {
                    return true;
                }
                if (seen.add(next)) {
                    queue.add(next);
                }
            }
        }
        return false;
    }
}
