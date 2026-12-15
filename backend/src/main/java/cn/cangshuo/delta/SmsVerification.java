package cn.cangshuo.delta;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.cangshuo.delta.Api.*;

// 没有发送器就拒绝发码。仅测试源码提供内存收件箱，HTTP 响应和日志均不回显验证码。
interface SmsGateway {
    enum Result { WAITING, DELIVERED, FAILED }
    default boolean supports(String purpose) { return true; }
    // 有效流水号表示已受理，空串表示明确拒绝；网络结果未知时抛异常，绝不自动重发。
    String send(String requestId,String phone,String purpose,String code);
    Result query(String requestId,String phone,String purpose,String bizId,String day);
}

@Component
class ChallengeRenderer {
    private final SecureRandom random=new SecureRandom();

    String png(String answer) {
        var image=new BufferedImage(154,52,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0,0,154,52);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,34));
            for(int i=0;i<answer.length();i++) {
                var original=g.getTransform();
                g.translate(7+29*i,37+random.nextInt(7));
                g.rotate((random.nextDouble()-.5)*.5);
                g.setColor(new Color(15,25+random.nextInt(50),60+random.nextInt(95)));
                g.drawString(answer.substring(i,i+1),0,0);
                g.setTransform(original);
            }
            g.setColor(new Color(82,112,158));
            for(int i=0;i<5;i++) g.drawLine(random.nextInt(35),random.nextInt(52),123+random.nextInt(31),random.nextInt(52));
            var bytes=new ByteArrayOutputStream();
            ImageIO.write(image,"png",bytes);
            return Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch(IOException e) { throw fail(50300); }
        finally { g.dispose(); }
    }
}

@Service
class SmsVerification {
    private final Db db;
    private final AccountSecrets secrets;
    private final ObjectProvider<SmsGateway> gateways;
    private final ChallengeRenderer renderer;
    private final SmsReceipts receipts;
    private final TransactionTemplate tx;
    private final SecureRandom random=new SecureRandom();

    SmsVerification(Db db,AccountSecrets secrets,ObjectProvider<SmsGateway> gateways,ChallengeRenderer renderer,
                    SmsReceipts receipts,PlatformTransactionManager manager) {
        this.receipts=receipts; tx=new TransactionTemplate(manager);
        this.db=db; this.secrets=secrets; this.gateways=gateways; this.renderer=renderer;
    }

    // 同一行既负责并发互斥，也使多实例和重启共用冷却/限频。
    private void rate(String key,int limit,int windowSecs,int cooldownSecs) {
        byte[] bucket=secrets.mac("rate",key);
        db.update("""
            INSERT INTO auth_rate_bucket VALUES(?,0,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
            ON DUPLICATE KEY UPDATE bucket_id=bucket_id
            """,bucket);
        var row=db.one("""
            SELECT attempts,TIMESTAMPDIFF(SECOND,window_at,UTC_TIMESTAMP(3)) elapsed,
              TIMESTAMPDIFF(SECOND,last_at,UTC_TIMESTAMP(3)) gap
            FROM auth_rate_bucket WHERE bucket_id=? FOR UPDATE
            """,bucket);
        boolean reset=Db.num(row,"elapsed")>=windowSecs;
        long count=Db.num(row,"attempts");
        require((count==0 || Db.num(row,"gap")>=cooldownSecs) && (reset || count<limit),42900);
        db.update("""
            UPDATE auth_rate_bucket SET attempts=?,last_at=UTC_TIMESTAMP(3),
              window_at=IF(?,UTC_TIMESTAMP(3),window_at) WHERE bucket_id=?
            """,reset?1:count+1,reset,bucket);
    }

    @Transactional
    public Map<String,Object> challenge(String ip) {
        require(gateways.getIfAvailable()!=null,50300);
        rate("image:"+ip,12,60,0);
        db.update("DELETE FROM auth_challenge WHERE expires_at<=UTC_TIMESTAMP(3) LIMIT 100");
        db.update("DELETE FROM auth_sms_code WHERE expires_at<=UTC_TIMESTAMP(3) LIMIT 100");
        db.update("DELETE FROM auth_rate_bucket WHERE last_at<UTC_TIMESTAMP(3)-INTERVAL 1 DAY LIMIT 100");
        String id=UUID.randomUUID().toString(), answer=Integer.toString(random.nextInt(10000,100000));
        db.update("INSERT INTO auth_challenge VALUES(?,?,UTC_TIMESTAMP(3)+INTERVAL 2 MINUTE)",
            id,secrets.mac("image",id+":"+ip+":"+answer));
        return Map.of("challengeId",id,"imageBase64",renderer.png(answer));
    }

    @Transactional(propagation=Propagation.NEVER)
    public void send(String ip,String phone,String purpose,String challengeId,String answer,Runnable authorizeReservation) {
        sendScoped(ip,phone,purpose,challengeId,answer,authorizeReservation,"");
    }

    @Transactional(propagation=Propagation.NEVER)
    public void sendBinding(String ip,String phone,String challengeId,String answer,Runnable authorize,String flowId) {
        sendScoped(ip,phone,"OAUTH_BIND",challengeId,answer,authorize,":"+flowId);
    }

    private void sendScoped(String ip,String phone,String purpose,String challengeId,String answer,
                            Runnable authorizeReservation,String scope) {
        SmsGateway gateway=gateways.getIfAvailable();
        require(gateway!=null && gateway.supports(purpose),50300);
        String hash=secrets.phoneHash(phone);
        String code=String.format(Locale.ROOT,"%06d",random.nextInt(1000000));
        String id=UUID.randomUUID().toString().replace("-","");
        record Reservation(Api.Failure error,boolean skip) {}
        Reservation reservation=tx.execute(status->{
            // 验证失败仍须提交图形码消费和限流；预留失败则整笔回滚。
            try { consume(ip,hash,challengeId,answer); }
            catch(Api.Failure e) { return new Reservation(e,false); }
            // Share the same identity lock as cancellation. Do not recreate a deleted account's
            // delivery or disclose the tombstone to the public caller.
            var recipient=db.find("SELECT user_id,account_status FROM usr_account WHERE phone_hash=? FOR SHARE",hash);
            authorizeReservation.run();
            if(recipient!=null && "DELETED".equals(recipient.get("account_status"))) return new Reservation(null,true);
            byte[] mac=secrets.mac("sms",hash+":"+purpose+scope+":"+code);
            db.update("""
                INSERT INTO auth_sms_code(phone_hash,purpose,code_mac,attempts_left,expires_at,issue_id)
                VALUES(?,?,?,0,UTC_TIMESTAMP(3)+INTERVAL 5 MINUTE,?) AS n
                ON DUPLICATE KEY UPDATE code_mac=n.code_mac,attempts_left=0,expires_at=n.expires_at,issue_id=n.issue_id
                """,hash,purpose,mac,id);
            receipts.reserve(id,phone,purpose);
            if(recipient!=null) db.update("INSERT INTO auth_sms_pending_owner(issue_id,user_id) VALUES(?,?)",
                id,recipient.get("user_id"));
            return new Reservation(null,false);
        });
        require(reservation!=null,50300);
        if(reservation.error()!=null) throw reservation.error();
        if(reservation.skip()) return;
        // 渠道调用不占用数据库连接。返回受理前 attempts_left=0，验证码不可用。
        String biz;
        try { biz=gateway.send(id,phone,purpose,code); }
        catch(RuntimeException unknown) { biz=null; }
        require(receipts.complete(id,biz),50300);
    }

    private void consume(String ip,String hash,String challengeId,String answer) {
        var challenge=db.find("""
            SELECT answer_mac FROM auth_challenge WHERE challenge_id=? AND expires_at>UTC_TIMESTAMP(3) FOR UPDATE
            """,challengeId);
        require(challenge!=null,40000);
        db.update("DELETE FROM auth_challenge WHERE challenge_id=?",challengeId);
        require(MessageDigest.isEqual((byte[])challenge.get("answer_mac"),
            secrets.mac("image",challengeId+":"+ip+":"+answer)),40000);
        rate("ip:"+ip,20,3600,0);
        rate("recipient:"+hash,5,3600,60);
    }

    // 无论随后的登录、改密或注销事务是否成功，错误次数与一次性消费都必须提交。
    @Transactional(propagation=Propagation.REQUIRES_NEW,noRollbackFor=Api.Failure.class)
    public void verify(String hash,String purpose,String code) {
        verifyScoped(hash,purpose,code,"");
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW,noRollbackFor=Api.Failure.class)
    public void verifyBinding(String hash,String code,String flowId) {
        verifyScoped(hash,"OAUTH_BIND",code,":"+flowId);
    }

    private void verifyScoped(String hash,String purpose,String code,String scope) {
        require(code!=null && code.matches("[0-9]{6}"),40000);
        var row=db.find("""
            SELECT code_mac FROM auth_sms_code WHERE phone_hash=? AND purpose=? AND
            expires_at>UTC_TIMESTAMP(3) AND attempts_left>0 FOR UPDATE
            """,hash,purpose);
        require(row!=null,40100);
        if(!MessageDigest.isEqual((byte[])row.get("code_mac"),secrets.mac("sms",hash+":"+purpose+scope+":"+code))) {
            db.update("UPDATE auth_sms_code SET attempts_left=attempts_left-1 WHERE phone_hash=? AND purpose=?",hash,purpose);
            throw fail(40100);
        }
        db.update("DELETE FROM auth_sms_code WHERE phone_hash=? AND purpose=?",hash,purpose);
    }
}
