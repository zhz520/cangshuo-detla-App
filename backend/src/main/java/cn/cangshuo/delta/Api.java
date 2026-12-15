package cn.cangshuo.delta;

import java.util.*;
import java.sql.SQLException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

record Api<T>(int code, String message, T data) {
    static <T> Api<T> ok(T value) { return new Api<>(200,"OK",value); }
    static Failure fail(int code) { return new Failure(code); }
    static void require(boolean valid,int code) { if (!valid) throw fail(code); }
    static final class Failure extends RuntimeException {
        final int code;
        Failure(int code) { this.code=code; }
    }
}

@RestControllerAdvice
class Errors {
    static final Map<Integer,String> codes = Map.ofEntries(
        Map.entry(40000,"INVALID_INPUT"), Map.entry(40001,"WORKSPACE_MISMATCH"),
        Map.entry(40002,"IDEMPOTENCY_KEY_REQUIRED"), Map.entry(40100,"AUTH_REQUIRED"),
        Map.entry(40203,"WECHAT_PS_AUTH_BROKEN"), Map.entry(40301,"CLUB_NOT_JOINED"),
        Map.entry(40302,"STAFF_PERMISSION_DENIED"), Map.entry(40318,"ADULT_VERIFY_REQUIRED"),
        Map.entry(40319,"MINOR_CONSUMPTION_FORBIDDEN"), Map.entry(40320,"SKU_NOT_APPROVED"),
        Map.entry(40400,"NOT_FOUND"), Map.entry(40900,"IDEMPOTENCY_CONFLICT"),
        Map.entry(40901,"PLAYER_GLOBAL_BUSY"), Map.entry(40902,"BOSS_LOCKED_BY_OTHER_CS"),
        Map.entry(40903,"CS_LOCK_COOLDOWN"), Map.entry(40904,"PROMOTER_SELF_REFERRAL"),
        Map.entry(40905,"REFUND_QUOTA_EXCEEDED"),
        Map.entry(40906,"UNSETTLED"), Map.entry(40907,"INVALID_STATE"),
        Map.entry(41300,"FILE_TOO_LARGE"), Map.entry(AndroidReleaseGate.REQUIRED,AndroidReleaseGate.REASON),
        Map.entry(40101,"OAUTH_INVALID"), Map.entry(40908,"OAUTH_LINK_CONFLICT"),
        Map.entry(50301,"PROVIDER_NOT_CONFIGURED"), Map.entry(42900,"RATE_LIMIT"),
        Map.entry(50300,"UNAVAILABLE"), Map.entry(50000,"INTERNAL_ERROR"));

    @ExceptionHandler(Exception.class)
    ResponseEntity<Api<Void>> handle(Exception ex) {
        int code = switch (ex) {
            case Api.Failure e -> e.code;
            case MaxUploadSizeExceededException e -> 41300;
            case org.springframework.web.servlet.resource.NoResourceFoundException e -> 40400;
            case org.springframework.web.bind.ServletRequestBindingException e -> 40000;
            case org.springframework.web.bind.MethodArgumentNotValidException e -> 40000;
            case org.springframework.http.converter.HttpMessageNotReadableException e -> 40000;
            case org.springframework.beans.TypeMismatchException e -> 40000;
            case IllegalArgumentException e -> 40000;
            case DuplicateKeyException e -> 40907;
            default -> 50000;
        };
        for (Throwable t=ex;t!=null;t=t.getCause()) {
            if (t instanceof SQLException s && "45000".equals(s.getSQLState())) {
                code=40907;
                for (int key:codes.keySet()) if (s.getMessage().startsWith(key+" ")) code=key;
                break;
            }
        }
        if(code==50000) org.slf4j.LoggerFactory.getLogger(Errors.class).error("Request failed: {} at {}",
            ex.getClass().getName(),ex.getStackTrace()[0]);
        return ResponseEntity.status(code/100).body(new Api<>(code,codes.get(code),null));
    }
}
