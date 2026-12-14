package cn.cangshuo.delta;

import java.lang.annotation.*;

@Target({ElementType.METHOD,ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@interface Access {
    enum Scope { PUBLIC, ACCOUNT, STORE, MEMBER, BOOSTER, MERCHANT }
    Scope value();
    String permission() default "";
    String alternativeRead() default "";
    boolean write() default false;
}
