package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.security.Signature;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static cn.cangshuo.delta.WeChatPartnerFixture.*;
import static cn.cangshuo.delta.WeChatBillTest.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Separate channel simulator. Both statements come from the merchant's signed
 * requests and the partner's own IDs, timestamps and tariffs. No DB exports.
 */
final class WeChatDayFixture {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    static class Observation {
        @org.springframework.context.annotation.Bean
        Settlement.Observation compressedDays() { return days->2*days; }
    }
    private long expire;
    private boolean signedPost,remainder;
    private String booked;
    private final WeChatPaySuite suite;
    private final PlatformTransactionManager tx;
    private final WeChatAppJournal.Profile profile=new WeChatAppJournal.Profile(2,WeChatPaySuite.version,SP,"isolated-contract");
    private final WeChatSettlement worker;
    private final Settlement settlement;
    private Clock responseClock=Clock.systemUTC();
    private String split,refund,back,at,refundId;
    private final String splitId="51"+Db.id(),backId="53"+Db.id();
    private final Map<String,ObjectNode> snapshots=new HashMap<>();
    private final Set<String> submitted=new HashSet<>();
    private final Set<String> firstRead=new HashSet<>();

    WeChatDayFixture(WeChatPaySuite suite,PlatformTransactionManager tx,Settlement settlement) {
        this.suite=suite; this.tx=tx; this.settlement=settlement;
        worker=new WeChatSettlement(suite.db,settlement,profile,wire(this::transport,Clock.systemUTC()),tx);
    }

    LocalDate day() { return Instant.ofEpochSecond(suite.paymentSeconds).atZone(WeChatBill.ZONE).toLocalDate(); }
    private static void verify(WeChatV3.Request request) throws Exception {
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        var matcher=WeChatPaySuite.Partner.AUTH.matcher(request.authorization());
        assertTrue(matcher.matches());
        var verifier=Signature.getInstance("SHA256withRSA");
        verifier.initVerify(issuer.getPublic());
        String target=request.uri().toString().substring(WeChatV3.ORIGIN.length());
        verifier.update((request.method()+"\n"+target+"\n"+matcher.group(2)+"\n"+matcher.group(1)+"\n").getBytes(UTF_8));
        verifier.update(request.body());
        verifier.update((byte)10);
        assertTrue(verifier.verify(Base64.getDecoder().decode(matcher.group(3))));
    }

    private WeChatV3.Response transport(WeChatV3.Request req) throws IOException {
        try {
            verify(req);
            String path=req.uri().getPath();
            if(booked==null) booked=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString();
            String time=booked;
            if(req.method().equals("POST")) {
                var in=suite.json.readTree(req.body());
                assertEquals(SUB,in.path("sub_mchid").asText());
                var out=suite.json.createObjectNode().put("sub_mchid",SUB);
                String query;
                switch(path) {
                    case "/v3/profitsharing/orders" -> {
                        assertEquals(APP,in.path("appid").asText());
                        assertEquals(suite.paymentTx,in.path("transaction_id").asText());
                        assertTrue(in.path("unfreeze_unsplit").asBoolean());
                        assertEquals(1,in.path("receivers").size());
                        assertEquals(SP,in.at("/receivers/0/account").asText());
                        assertEquals(119,in.at("/receivers/0/amount").asInt());
                        split=in.get("out_order_no").asText();
                        out.put("order_id",splitId).put("out_order_no",split).put("transaction_id",suite.paymentTx)
                            .put("state","FINISHED");
                        var r=out.putArray("receivers");
                        r.addObject().put("account",SP).put("type","MERCHANT_ID").put("amount",119).put("detail_id","611")
                            .put("create_time",time).put("finish_time",time).put("result","SUCCESS");
                        r.addObject().put("account",SUB).put("type","MERCHANT_ID").put("amount",1871).put("detail_id","612")
                            .put("create_time",time).put("finish_time",time).put("result","SUCCESS");
                        query=path+"/"+split+"?sub_mchid="+SUB+"&transaction_id="+suite.paymentTx;
                    }
                    case "/v3/refund/domestic/refunds" -> {
                        assertEquals(suite.paymentTx,in.path("transaction_id").asText());
                        assertEquals(1990,in.at("/amount/total").asInt());
                        assertEquals(995,in.at("/amount/refund").asInt());
                        assertEquals("CNY",in.at("/amount/currency").asText());
                        refundId="52"+Db.id();
                        refund=in.get("out_refund_no").asText();
                        out.put("refund_id",refundId).put("out_refund_no",refund).put("transaction_id",suite.paymentTx)
                            .put("out_trade_no",suite.paymentAction).put("channel","ORIGINAL").put("status","SUCCESS")
                            .put("create_time",time).put("success_time",time);
                        out.putObject("amount").put("total",1990).put("payer_total",1990).put("settlement_total",1990)
                            .put("refund",995).put("payer_refund",995).put("settlement_refund",995)
                            .put("discount_refund",0).put("currency","CNY");
                        query=path+"/"+refund+"?sub_mchid="+SUB;
                    }
                    case "/v3/profitsharing/return-orders" -> {
                        assertEquals(split,in.path("out_order_no").asText());
                        assertEquals(SP,in.path("return_mchid").asText());
                        assertEquals(remainder?59:60,in.path("amount").asInt());
                        back=in.get("out_return_no").asText();
                        out.put("order_id",splitId).put("out_order_no",split).put("out_return_no",back)
                            .put("return_mchid",SP).put("amount",remainder?59:60).put("result","SUCCESS")
                            .put("return_id",remainder?"54"+Db.id():backId)
                            .put("create_time",time).put("finish_time",time);
                        query=path+"/"+back+"?sub_mchid="+SUB+"&out_order_no="+split;
                    }
                    default -> throw new AssertionError(path);
                }
                assertTrue(submitted.add(query),"no second POST, even after a lost result");
                snapshots.put(query,out);
                if(signedPost) {
                    var signed=sign(200,suite.json.writeValueAsBytes(out),Instant.now().getEpochSecond());
                    out.put("status","CLOSED").remove("success_time");
                    firstRead.add(query);
                    return new WeChatV3.Response(200,signed.signed(),signed.body());
                }
                throw new IOException("lost after channel recorded the request");
            }
            String target=path+"?"+req.uri().getRawQuery();
            var out=snapshots.get(target);
            assertNotNull(out);
            var reply=sign(200,suite.json.writeValueAsBytes(out),responseClock.instant().getEpochSecond());
            if(expire>0 && firstRead.add(target)) {
                // The provider finished successfully but the worker lost its
                // lease before it could book. Next signed query contradicts it.
                suite.db.update("""
                    UPDATE fin_action SET next_check_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND
                    WHERE club_id=2 AND action_id=? AND state='SENT'
                    """,expire);
                out.put("status","CLOSED").remove("success_time");
            } else if(expire==0 && firstRead.add(target)) reply.body()[0]=' ';
            return new WeChatV3.Response(200,reply.signed(),reply.body());
        } catch(IOException ex) { throw ex; }
        catch(Exception ex) { throw new AssertionError(ex); }
    }

    long complete() { return complete(false); }

    long complete(boolean discrepancy) { return complete(discrepancy,false); }

    long completeForClosure(boolean refund) { return complete(false,false,false,refund); }

    private long complete(boolean discrepancy,boolean team) { return complete(discrepancy,team,true,true); }

    private long complete(boolean discrepancy,boolean team,boolean withComplaint,boolean withRefund) {
        var db=suite.db;
        // The shared seed contains two synthetic ranking examples timestamped
        // "now", but no channel IDs. Keep them outside this new partner day.
        db.update("""
            UPDATE trd_order SET paid_at=UTC_TIMESTAMP()-INTERVAL 7 DAY,completed_at=UTC_TIMESTAMP()-INTERVAL 7 DAY
            WHERE club_id=2 AND order_id IN (502,503) AND order_no IN ('LOCAL-502','LOCAL-503')
              AND paid_attempt_no IS NULL AND channel_trade_no=''
            """);
        long order=suite.paidOrder();
        at=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").format(
            Instant.ofEpochSecond(suite.paymentSeconds).atZone(WeChatBill.ZONE));
        var player=suite.login("5371692").booster(2);
        var cs=suite.login("3902785").merchant(2);
        var finance=suite.login("6942803").merchant(2);
        long staff=Db.id();
        db.update("INSERT INTO club_staff(staff_id,club_id,user_id,staff_name) VALUES(?,2,105,'independent')",staff);
        db.update("INSERT INTO club_staff_role_rel(club_id,staff_id,role_id) VALUES(2,?,302)",staff);
        db.update("""
            UPDATE club_player_profile SET commission_share_bps=6000,work_duty_status='ON_DUTY',next_duty_at=NULL
            WHERE club_id=2 AND player_profile_id=210
            """);
        suite.post(player,"/api/v1/player/hall/orders/"+order+"/grab",Map.of());
        if(team) {
            // A replaced worker still owns a fixed part of the accepted pool.
            db.update("UPDATE order_player SET share_bps=4000 WHERE club_id=2 AND order_id=? AND player_profile_id=210",order);
            db.update("""
                INSERT INTO order_player(club_id,order_id,player_profile_id,share_bps,state)
                VALUES(2,?,220,2000,'REPLACED')
                """,order);
        }
        suite.post(player,"/api/v1/player/orders/"+order+"/complete",Map.of("detail","done"));
        db.update("UPDATE club_tenant SET settle_hold_days=1 WHERE club_id=2");
        var accept=suite.post(suite.buyer,"/api/v1/orders/"+order+"/accept",Map.of());
        assertFalse(accept.path("settled").asBoolean());
        worker.release(order);
        assertTrue(submitted.isEmpty());
        if(team) return order;
        if(withComplaint) db.update("INSERT INTO order_complaint(club_id,order_id,customer_user_id,reason) VALUES(2,?,107,'hold')",order);
        try { Thread.sleep(2100); }
        catch(InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
        if(withComplaint) {
            worker.release(order);
            assertTrue(submitted.isEmpty());
            db.update("UPDATE order_complaint SET state='CLOSED' WHERE club_id=2 AND order_id=?",order);
        }
        if(withRefund) {
            var early=suite.post(suite.buyer,"/api/v1/orders/"+order+"/refunds",Map.of("amountCents",1,"reason","held"));
            worker.release(order);
            assertTrue(submitted.isEmpty());
            suite.post(cs,"/merchant-api/v1/refunds/"+early.path("refundId").asLong()+"/cs-review",Map.of("approve",false));
        }
        assertTrue(worker.mature().contains(order));
        worker.release(order);
        perform(order,"SPLIT_AND_UNFREEZE");
        if(!withRefund) {
            assertEquals(1,submitted.size());
            assertEquals(WeChatDayBook.Result.STORED,ingest(false));
            return order;
        }
        var r=suite.post(suite.buyer,"/api/v1/orders/"+order+"/refunds",Map.of("amountCents",995,"reason","partial"));
        long rid=r.path("refundId").asLong();
        String path="/merchant-api/v1/refunds/"+rid;
        var decision=Map.of("approve",true);
        suite.post(cs,path+"/cs-review",decision);
        suite.call(cs,"POST",path+"/approve-online",decision,HttpSuite.key(),40905);
        suite.call(player.merchant(2),"POST",path+"/approve-online",decision,HttpSuite.key(),40302);
        suite.post(finance,path+"/approve-online",decision);
        perform(order,"CUSTOMER_REFUND");
        assertEquals(60,db.number("SELECT platform_fee_return_cents FROM trd_order_refund WHERE refund_id=?",rid));
        assertEquals(0,db.number("SELECT returned_split_cents FROM trd_wechat_profit_sharing WHERE order_id=?",order));
        perform(order,"COMMISSION_RETURN");
        assertEquals(60,db.number("SELECT returned_split_cents FROM trd_wechat_profit_sharing WHERE order_id=?",order));
        assertEquals(3,submitted.size());
        assertEquals(WeChatDayBook.Result.STORED,ingest(discrepancy));
        return order;
    }

    private void perform(long order,String kind) {
        var db=suite.db;
        long id=db.number("SELECT action_id FROM fin_action WHERE club_id=2 AND order_id=? AND kind=?",order,kind);
        if(!kind.equals("SPLIT_AND_UNFREEZE")) {
            assertTrue(worker.due().contains(id));
            worker.follow(id);
        }
        assertEquals("UNKNOWN",db.one("SELECT state FROM fin_action WHERE action_id=?",id).get("state"));
        if(kind.equals("CUSTOMER_REFUND")) {
            assertEquals(995,db.number("SELECT refund_pending_cents FROM trd_order WHERE order_id=?",order));
            suite.call(suite.buyer,"POST","/api/v1/orders/"+order+"/refunds",
                Map.of("amountCents",996,"reason","would exceed"),HttpSuite.key(),40905);
        }
        if(kind.equals("COMMISSION_RETURN")) {
            assertEquals(995,db.number("SELECT refunded_online_cents FROM trd_order WHERE order_id=?",order));
            assertEquals(0,db.number("SELECT refund_pending_cents FROM trd_order WHERE order_id=?",order));
        }
        worker.follow(id);
        worker.follow(id);
        assertEquals("SUCCESS",db.one("SELECT state FROM fin_action WHERE action_id=?",id).get("state"));
        assertEquals(1,db.number("SELECT COUNT(*) FROM wx_settlement_proof WHERE action_id=?",id));
    }

    void refundRemainder(long order) {
        remainder=true;
        booked=null;
        long rid=suite.post(suite.buyer,"/api/v1/orders/"+order+"/refunds",
            Map.of("amountCents",995,"reason","remaining")).path("refundId").asLong();
        String path="/merchant-api/v1/refunds/"+rid;
        suite.post(suite.login("3902785").merchant(2),path+"/cs-review",Map.of("approve",true));
        suite.post(suite.login("6942803").merchant(2),path+"/approve-online",Map.of("approve",true));
        for(String leg:List.of("CUSTOMER_REFUND","COMMISSION_RETURN")) {
            long id=suite.db.number("SELECT action_id FROM refund_leg WHERE club_id=2 AND refund_id=? AND leg=?",rid,leg);
            worker.follow(id);
            worker.follow(id);
            worker.follow(id);
            assertEquals("SUCCESS",suite.db.one("SELECT state FROM fin_action WHERE action_id=?",id).get("state"));
            assertEquals(1,suite.db.number("SELECT COUNT(*) FROM wx_settlement_proof WHERE action_id=?",id));
        }
        assertEquals(119,suite.db.number("SELECT returned_split_cents FROM trd_wechat_profit_sharing WHERE order_id=?",order));
        assertEquals(5,submitted.size());
    }

    void team() {
        var db=suite.db;
        long order=complete(false,true);
        String wallet="SELECT withdrawable_cents FROM club_player_profile WHERE club_id=2 AND player_profile_id=?";
        String earned="SELECT earned_cents FROM player_earning WHERE club_id=2 AND order_id=? AND player_profile_id=?";
        long old=db.number(wallet,220),current=db.number(wallet,210);
        assertEquals(796,db.number(earned,order,210));
        assertEquals(398,db.number(earned,order,220));
        var cs=suite.login("3902785").merchant(2);
        var finance=suite.login("6942803").merchant(2);
        for(int i=1;i<=2;i++) {
            long rid=suite.post(suite.buyer,"/api/v1/orders/"+order+"/refunds",
                Map.of("amountCents",995,"reason","partial")).path("refundId").asLong();
            String path="/merchant-api/v1/refunds/"+rid;
            var decision=i==1?Map.of("approve",true,"responsiblePlayerId",210,"reason","confirmed failure"):
                Map.of("approve",true);
            suite.post(cs,path+"/cs-review",decision);
            suite.post(finance,path+"/approve-online",decision);
            long id=db.number("SELECT action_id FROM refund_leg WHERE club_id=2 AND refund_id=? AND leg='CUSTOMER_REFUND'",rid);
            worker.follow(id);
            worker.follow(id);
            worker.follow(id);
            assertEquals(995*i,db.number("SELECT refunded_online_cents FROM trd_order WHERE order_id=?",order));
            var hold=db.one("SELECT * FROM wx_hold_refund WHERE club_id=2 AND refund_id=?",rid);
            assertEquals(i==1?"ASSIGNED":"NO_TEAM_DEBIT",hold.get("basis"));
            assertEquals(i==1?398:0,Db.num(hold,"charged_cents"));
            assertEquals(398,db.number(earned,order,210));
            assertEquals(398,db.number(earned,order,220));
            assertEquals(old,db.number(wallet,220));
            assertEquals(current,db.number(wallet,210));
        }
        assertThrows(org.springframework.dao.DataAccessException.class,()->
            db.update("UPDATE wx_hold_refund SET charged_cents=0 WHERE club_id=2 AND order_id=?",order));
        assertThrows(org.springframework.dao.DataAccessException.class,()->
            db.update("DELETE FROM wx_earning_hold WHERE club_id=2 AND order_id=?",order));
        try { Thread.sleep(2100); }
        catch(InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
        assertTrue(worker.mature().contains(order));
        worker.release(order);
        worker.release(order);
        assertEquals("SETTLED",db.one("SELECT settled_status FROM trd_order WHERE order_id=?",order).get("settled_status"));
        assertEquals(old+398,db.number(wallet,220));
        assertEquals(current+398,db.number(wallet,210));
        assertEquals(0,db.number("SELECT COUNT(*) FROM trd_wechat_profit_sharing WHERE club_id=2 AND order_id=?",order));
        assertEquals(2,submitted.size());
    }

    void archive() {
        long order=complete(false,true);
        suite.call(suite.buyer,"DELETE","/api/v1/my-clubs/2",null,HttpSuite.key(),200);
        String details="/api/v1/order-archive/2/"+order;
        assertTrue(suite.get(suite.buyer,details).path("canApply").asBoolean());
        suite.call(suite.buyer,"GET","/api/v1/orders/"+order,null,null,40301);
        suite.call(suite.login("3902785").at(2),"GET",details,null,null,40400);
        var request=suite.post(suite.buyer,"/api/v1/orders/"+order+"/refunds?scope=archive",
            Map.of("amountCents",995,"reason","original buyer"));
        assertEquals("WAIT_CS_REVIEW",request.path("status").asText());
        assertEquals(0,suite.db.number("SELECT COUNT(*) FROM refund_leg WHERE club_id=2 AND order_id=?",order));
        assertEquals(1,suite.db.number("SELECT COUNT(*) FROM club_member_binding WHERE club_id=2 AND user_id=107 AND member_status='LEFT'"));
    }

    void cutoff() {
        long order=suite.paidOrder();
        var paid=LocalDateTime.ofEpochSecond(suite.paymentSeconds,0,ZoneOffset.UTC);
        var expiry=paid.plusYears(1);
        assertTrue(WeChatSettlement.inWindow(suite.paymentSeconds,expiry.minusSeconds(46)));
        assertFalse(WeChatSettlement.inWindow(suite.paymentSeconds,expiry.minusSeconds(45)));
        assertFalse(WeChatSettlement.inWindow(suite.paymentSeconds,paid.minusSeconds(1)));
        long sent=ready(order),unsent=ready(order);
        worker.follow(sent);
        assertEquals("UNKNOWN",suite.db.one("SELECT state FROM fin_action WHERE action_id=?",sent).get("state"));
        responseClock=Clock.fixed(expiry.toInstant(ZoneOffset.UTC),ZoneOffset.UTC);
        var later=new WeChatSettlement(suite.db,settlement,profile,wire(this::transport,responseClock),tx);
        later.follow(unsent);
        later.follow(unsent);
        assertEquals(1,suite.db.number("""
            SELECT COUNT(*) FROM fin_action WHERE action_id=? AND state='DISPUTED' AND evidence_ref LIKE 'WX_REFUND_WINDOW:%'
            """,unsent));
        later.follow(sent);
        assertEquals("SUCCESS",suite.db.one("SELECT state FROM fin_action WHERE action_id=?",sent).get("state"));
        assertEquals(995,suite.db.number("SELECT refund_pending_cents FROM trd_order WHERE order_id=?",order));
        assertEquals(995,suite.db.number("SELECT refunded_online_cents FROM trd_order WHERE order_id=?",order));
        assertEquals(1,submitted.size());
    }

    private long ready(long order) {
        var r=suite.post(suite.buyer,"/api/v1/orders/"+order+"/refunds",Map.of("amountCents",995,"reason","partial"));
        String path="/merchant-api/v1/refunds/"+r.path("refundId").asLong();
        suite.post(suite.login("3902785").merchant(2),path+"/cs-review",Map.of("approve",true));
        suite.post(suite.login("5371692").merchant(2),path+"/approve-online",Map.of("approve",true));
        return suite.db.number("SELECT action_id FROM refund_leg WHERE club_id=2 AND refund_id=? AND leg='CUSTOMER_REFUND'",
            r.path("refundId").asLong());
    }

    void stale() { stale(false); }
    void stale(boolean post) {
        signedPost=post;
        long order=suite.paidOrder();
        expire=ready(order);
        worker.follow(expire);
        assertEquals(1,suite.db.number("SELECT COUNT(*) FROM wx_settlement_observation WHERE action_id=? AND outcome='SUCCESS'",expire));
        worker.follow(expire);
        worker.follow(expire);
        assertEquals("DISPUTED",suite.db.one("SELECT state FROM fin_action WHERE action_id=?",expire).get("state"));
        if(post) assertEquals(1,suite.db.number("""
            SELECT COUNT(*) FROM wx_settlement_observation WHERE action_id=? AND source_kind='POST' AND outcome='SUCCESS'
            """,expire));
        assertEquals(2,suite.db.number("SELECT COUNT(DISTINCT result_digest) FROM wx_settlement_observation WHERE action_id=?",expire));
        assertEquals(995,suite.db.number("SELECT refund_pending_cents FROM trd_order WHERE order_id=?",order));
        assertEquals(0,suite.db.number("SELECT refunded_online_cents FROM trd_order WHERE order_id=?",order));
        assertEquals(1,submitted.size());
    }

    WeChatDayBook.Result ingest(boolean discrepancy) {
        // Neither business tables nor internal postings participate in these files.
        String payment=line(at,APP,SP,SUB,"",suite.paymentTx,suite.paymentAction,"test","APP","SUCCESS","bank","CNY",
            "19.90","0","0","0","0","0","","","",""+suite.paymentAttach,"0","0%","19.90","0","");
        String event=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").format(Instant.parse(booked).atZone(WeChatBill.ZONE));
        boolean refunded=refund!=null;
        String customer=refunded?line(event,APP,SP,SUB,"",suite.paymentTx,suite.paymentAction,"test","APP","REFUND","bank","CNY",
            "0","0",refundId,refund,"9.95","0","ORIGINAL","SUCCESS","",suite.paymentAttach,"0","0%","0","9.95",""):null;
        byte[] trade=(refunded?String.join("\n",HEADER,payment,customer,TOTAL,line("2","19.90","9.95","0","0","19.90","9.95")):
            String.join("\n",HEADER,payment,TOTAL,line("1","19.90","0","0","0","19.90","0"))).getBytes(UTF_8);
        String feeReturn=discrepancy?"0.59":"0.60";
        String share=line(event,SP,SUB,suite.paymentTx,splitId,"611",split,"19.90",SP,"1.19","分出","成功","","");
        String unfreeze=line(event,SP,SUB,suite.paymentTx,splitId,"612",split,"19.90",SUB,"18.71","解冻","成功","","");
        byte[] sharing=(refunded?String.join("\n",SPLIT,share,unfreeze,
            line(event,SP,SUB,suite.paymentTx,backId,"613",back,"19.90",SP,feeReturn,"分账回退","成功","",""),
            SUM,line("3","1.19","0","18.71",feeReturn)):
            String.join("\n",SPLIT,share,unfreeze,SUM,line("2","1.19","0","18.71","0"))).getBytes(UTF_8);
        var next=Clock.fixed(day().plusDays(1).atTime(11,0).atZone(WeChatBill.ZONE).toInstant(),ZoneOffset.UTC);
        var api=wire(req->{
            try {
                verify(req);
                boolean sale=req.uri().getPath().equals("/v3/bill/tradebill");
                if(!sale) assertEquals("/v3/profitsharing/bills",req.uri().getPath());
                assertTrue(req.uri().getQuery().startsWith("bill_date="+day()+"&sub_mchid="+SUB));
                var data=manifest(sale?trade:sharing,LINK+(sale?"tr":"ps"));
                var r=sign(200,data,next.instant().getEpochSecond());
                return new WeChatV3.Response(200,r.signed(),r.body());
            } catch(Exception e) { throw new AssertionError(e); }
        },next);
        return new WeChatDayBook(suite.db,profile,api,req->{
            try { verify(req); } catch(Exception ex) { throw new AssertionError(ex); }
            return new WeChatBill.Download(200,req.uri(),new ByteArrayInputStream(
                req.uri().toString().equals(LINK+"tr")?trade:sharing));
        },tx).ingest(day());
    }
}
