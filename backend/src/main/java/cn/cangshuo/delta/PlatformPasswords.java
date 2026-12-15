package cn.cangshuo.delta;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static cn.cangshuo.delta.Api.*;

/** Bounded step-up and rotation work. No reusable approval token or credential logging. */
final class PlatformPasswords {
    private static final Semaphore CAPACITY=new Semaphore(4);
    private static final BCryptPasswordEncoder ENCODER=new BCryptPasswordEncoder(12);
    private PlatformPasswords() {}

    private static <T>T bounded(Supplier<T> task) {
        require(CAPACITY.tryAcquire(),42900);
        try {return task.get();}
        finally {CAPACITY.release();}
    }
    static void confirm(String value,String stored) {
        require(value!=null && value.length()>=12 && value.getBytes(StandardCharsets.UTF_8).length<=72
            && value.indexOf('\0')<0 && bounded(()->ENCODER.matches(value,stored)),40302);
    }
    static void distinct(String value,String stored) {
        require(!bounded(()->ENCODER.matches(value,stored)),40302);
    }
    static String encode(String next,String current,String previousHash) {
        require(next!=null && next.length()>=16 && next.getBytes(StandardCharsets.UTF_8).length<=72
            && StandardCharsets.UTF_8.newEncoder().canEncode(next)
            && next.chars().noneMatch(Character::isISOControl) && !next.isBlank()
            && next.codePoints().distinct().count()>=8 && !next.equals(current),40000);
        if(previousHash!=null)distinct(next,previousHash);
        return bounded(()->ENCODER.encode(next));
    }
}
