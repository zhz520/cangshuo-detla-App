package cn.cangshuo.delta;

/** 附加业务域在用户行锁内检查未结事项。异常不作放行处理。 */
interface AccountClosureCheck {
    boolean blocked(long userId);

    // Platform preview must not trigger another domain's retention jobs.
    default boolean reviewBlocked(long userId) { return blocked(userId); }
}
