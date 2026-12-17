package cn.cangshuo.delta;

import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.TradeController.Item;

@Service
class Trade {
    private final Db db;
    private final Session s;
    private final Optional<WeChatIsv> gateway;
    Trade(Db db,Session s,Optional<WeChatIsv> gateway) { this.db=db; this.s=s; this.gateway=gateway; }

    record Quote(long skuId,long productId,String title,String skuName,long unitPriceCents,int quantity,
                 long payAmountCents,long feeRateBps,long configVersion,@com.fasterxml.jackson.annotation.JsonIgnore String receiver) {}
    private void checkAge(long uid) {
        require(db.find("SELECT 1 FROM usr_account WHERE user_id=? AND age_status='MINOR'",uid)==null,40319);
    }
    @Transactional
    public Quote quote(Item item) { return quoteFor(s.user(),item,s.client(),true); }
    private Quote quoteFor(long buyer,Item item,String buyerClient,boolean newOrder) {
        checkAge(buyer);
        if(newOrder) {
            // Same lock order as the independent writer; the INSERT trigger is authoritative.
            db.find("SELECT 1 FROM club_tenant WHERE club_id=? FOR SHARE",s.club());
            require(db.find("SELECT 1 FROM plat_lc_owner_order_stop WHERE club_id=? FOR SHARE",s.club())==null,40906);
        }
        var row=db.find("""
            SELECT sk.product_id,sk.name,sk.price_cents,p.title,p.game
            FROM product_sku sk JOIN product p USING(club_id,product_id)
            JOIN product_category c USING(club_id,category_id) JOIN sku_admission a USING(club_id,sku_id)
            WHERE sk.club_id=? AND sk.sku_id=? AND a.client_type=? AND a.approved_at<=UTC_TIMESTAMP(3)
             AND a.revoked_at IS NULL AND p.on_sale=1 AND p.purchase_mode='NORMAL' AND sk.on_sale=1 AND c.active=1 FOR SHARE
            """,s.club(),item.skuId(),buyerClient);
        require(row!=null,40320);
        long rate=0;
        if(item.playerId()!=null) {
            var player=db.find("""
                SELECT p.designation_bps FROM club_player_profile p JOIN usr_account u USING(user_id)
                WHERE p.club_id=? AND p.player_profile_id=? AND p.game=? AND p.audit_status='APPROVED'
                AND u.age_status='ADULT_VERIFIED' AND u.account_status='ACTIVE' AND p.user_id<>? FOR SHARE
                """,s.club(),item.playerId(),row.get("game"),buyer);
            require(player!=null,40000);
            rate=num(player,"designation_bps");
        }
        var config=db.find("""
            SELECT cfg.config_version,cfg.receiver_ref,cfg.app_ref,cfg.credential_ref,m.max_profit_sharing_bps,
                COALESCE(t.custom_fee_rate_bps,CAST(d.config_value AS UNSIGNED)) bps
            FROM club_tenant t JOIN club_payment_sub_merchant m USING(club_id)
            JOIN pay_config_version cfg ON cfg.club_id=t.club_id AND cfg.channel=m.channel AND BINARY cfg.receiver_ref=BINARY m.sub_mchid
            JOIN plat_system_config d ON d.config_key='default_fee_bps'
            WHERE t.club_id=? AND t.is_official_demo=0 AND t.club_status='ACTIVE' AND t.wechat_pay_enabled=1 AND m.applyment_status='ACTIVE'
              AND NOT EXISTS(SELECT 1 FROM gov_close_request r WHERE r.club_id=t.club_id)
              AND m.profit_sharing_authorized=1 AND m.ps_circuit_broken=0 AND cfg.state='ACTIVE' AND cfg.is_verified=1
              AND m.last_ps_check_at>UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE AND m.last_ps_check_at<=UTC_TIMESTAMP(3)
              AND (m.ps_valid_until>UTC_TIMESTAMP(3) OR (m.ps_valid_until IS NULL AND m.ps_serial=0
                  AND NOT EXISTS(SELECT 1 FROM ps_activation a WHERE a.club_id=t.club_id FOR SHARE)))
              AND m.max_profit_sharing_bps BETWEEN 1 AND 10000 AND d.config_value REGEXP '^[0-9]{1,5}$'
              AND NOT EXISTS(SELECT 1 FROM lab_ps_observation r WHERE r.club_id=t.club_id
                  AND r.config_version=cfg.config_version AND r.serial_no>m.ps_serial FOR SHARE) FOR SHARE
            """,s.club());
        require(gateway.isPresent() && config!=null && num(config,"max_profit_sharing_bps")>=num(config,"bps"),40203);
        if(gateway.get() instanceof WeChatPayProvider route) {
            require(db.isolated(false) && "APP_ANDROID".equals(s.client()) && route.profile().club()==s.club()
                && route.profile().version()==num(config,"config_version")
                && route.profile().credentialRef().equals(config.get("credential_ref"))
                && route.app().equals(config.get("app_ref")),40203);
        }
        long base=Checkout.unit(db,s.club(),row,item.addonIds());
        long price=Math.addExact(base,Money.fee(base,rate));
        require(price>0 && price<=Integer.MAX_VALUE/item.quantity(),40000);
        return new Quote(item.skuId(),num(row,"product_id"),row.get("title").toString(),row.get("name").toString(),
            price,item.quantity(),price*item.quantity(),num(config,"bps"),num(config,"config_version"),config.get("receiver_ref").toString());
    }
    Object create(Item item) { return createLine(s.user(),item,quote(item),null,0); }
    Object createFor(long buyerUid,Item item) {
        require(!item.fromCart() && buyerUid!=s.user() && s.access().value()==Access.Scope.MERCHANT,40302);
        db.one("""
            SELECT 1 FROM usr_account u JOIN club_member_binding b USING(user_id)
            WHERE b.club_id=? AND b.user_id=? AND b.member_status='JOINED' AND u.account_status='ACTIVE' FOR SHARE
            """,s.club(),buyerUid);
        require(db.find("SELECT 1 FROM usr_delete_request WHERE pending_user_id=?",buyerUid)==null,40907);
        // A PC agent can prepare an unpaid Android order, not impersonate the payer.
        // Approval and launch are checked again under the buyer's own mobile session.
        String client=s.client();
        if("MERCHANT_WEB".equals(client)) {
            require(s.access().write() && "orders.manage".equals(s.access().permission())
                && "MerchantOperations.proxy".equals(s.operation()),40302);
            client="APP_ANDROID";
        }
        return createLine(buyerUid,item,quoteFor(buyerUid,item,client,true),null,0,client);
    }
    Map<String,Object> createLine(long buyer,Item item,Quote q,Long batch,long discount) {
        return createLine(buyer,item,q,batch,discount,s.client());
    }
    private Map<String,Object> createLine(long buyer,Item item,Quote q,Long batch,long discount,String buyerClient) {
        OpsPolicy.assertNewBusiness(db,buyer);
        require(item.expectedCents()==null || q.payAmountCents()==item.expectedCents(),40907);
        Checkout.validateFields(db,s.club(),item);
        if(item.fromCart()) Checkout.consume(db,s.club(),buyer,item);
        long oid=id(),net=q.payAmountCents()-discount;
        require(net>0 && discount>=0,40000);
        db.update("""
            INSERT INTO trd_order(order_id,club_id,order_no,customer_user_id,order_mode,is_urgent,product_id,sku_id,
              product_snapshot_json,primary_player_profile_id,total_amount_cents,pay_amount_cents,sub_mchid,
              platform_fee_rate_bps,platform_fee_expected_cents,batch_id,coupon_discount_cents,service_fields,addons)
            VALUES(?,?,?,?,?,?,?,?,JSON_OBJECT('title',?,'name',?,'unitPriceCents',?,'quantity',?),?,?,?,?,?,?,?,?,?,?)
            """,oid,s.club(),"O"+oid,buyer,item.playerId()==null?"SELF_DISPATCH":"DESIGNATED",item.urgent(),
            q.productId(),q.skuId(),q.title(),q.skuName(),q.unitPriceCents(),q.quantity(),item.playerId(),
            q.payAmountCents(),net,q.receiver(),q.feeRateBps(),Money.fee(net,q.feeRateBps()),batch,discount,
            Checkout.json(item.fields()),Checkout.json(Checkout.ids(item.addonIds())));
        db.update("""
            INSERT INTO order_contract(club_id,order_id,client_type,quantity,config_version,receiver_ref)
            VALUES(?,?,?,?,?,?)
            """,s.club(),oid,buyerClient,item.quantity(),q.configVersion(),q.receiver());
        OrderRooms.create(db,s.club(),oid,buyer,false,false);
        return Map.of("orderId",oid,"orderStatus","WAIT_PAY","payAmountCents",net);
    }
    static void releaseCoupon(Db db,long club,long orderId,boolean demo) {
        String column=demo?"demo_order_id":"order_id";
        db.update("UPDATE coupon_claim SET "+column+"=NULL WHERE club_id=? AND "+column+"=?",club,orderId);
    }

    Map<String,Object> order(long id,boolean buyer) {
        return db.one("""
            SELECT o.*,c.config_version,c.receiver_ref,c.quantity,c.client_type FROM trd_order o
            JOIN order_contract c USING(club_id,order_id) WHERE o.club_id=? AND o.order_id=?
            AND (?=0 OR o.customer_user_id=?) FOR UPDATE
            """,s.club(),id,buyer?1:0,s.user());
    }
    WeChatIsv channel() { return gateway.orElseThrow(()->fail(50300)); }
    long action(Map<String,Object> order,String kind,String business,String parent,long cents,boolean internal) {
        return actionForClub(s.club(),order,kind,business,parent,cents,internal);
    }
    long splitAction(long club,Map<String,Object> lockedOrder,long cashCents) {
        require(club==num(lockedOrder,"club_id") && cashCents>=0 && lockedOrder.get("paid_attempt_no")!=null,40907);
        return actionForClub(club,lockedOrder,cashCents==0?"UNFREEZE":"SPLIT_AND_UNFREEZE",
            "S"+num(lockedOrder,"order_id"),lockedOrder.get("paid_attempt_no").toString(),cashCents,false);
    }
    long actionForClub(long club,Map<String,Object> order,String kind,String business,String parent,long cents,boolean internal) {
        require(club==num(order,"club_id"),40907);
        if(gateway.orElse(null) instanceof LocalIsv) rejectLocalOverride(club,num(order,"order_id"));
        long aid=id();
        var instruction=new WeChatIsv.Instruction(kind,business,cents,num(order,"config_version"),
            order.get("receiver_ref").toString(),parent);
        boolean confirmed=internal || channel().confirmsLocally(instruction);
        db.update("""
            INSERT INTO fin_action(action_id,club_id,order_id,kind,biz_no,parent_no,channel,config_version,receiver_ref,
                 cfg_verified,amount_cents,request_digest,state)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,UNHEX(SHA2(?,256)),?)
            """,aid,club,num(order,"order_id"),kind,business,parent,internal?"INTERNAL":"WECHAT_ISV_PS",
            internal?null:instruction.version(),internal?null:instruction.receiver(),internal?null:1,cents,instruction.toString(),
            confirmed?"SUCCESS":"READY");
        return aid;
    }

    // An order claimed by the authenticated journal can never be switched
    // to synthetic local confirmations, refunds or settlement instructions.
    private void rejectLocalOverride(long club,long order) {
        require(db.find("SELECT 1 FROM wx_app_attempt WHERE club_id=? AND order_id=? LIMIT 1 FOR SHARE",
            club,order)==null,40907);
    }

    static final String NO_OPEN_PAY_SQL="""
         AND o.paid_at IS NULL AND o.paid_attempt_no IS NULL AND o.channel_trade_no=''
         AND NOT EXISTS (SELECT 1 FROM fin_action f WHERE f.club_id=o.club_id AND f.order_id=o.order_id
                         AND f.kind='PAY' AND f.state NOT IN ('FAILED','CLOSED'))
         AND NOT EXISTS (
             SELECT 1 FROM wx_app_attempt x LEFT JOIN wx_app_dispatch d USING(club_id,action_id)
             LEFT JOIN wx_app_resolution y USING(club_id,action_id)
             LEFT JOIN wx_app_review z USING(club_id,action_id)
             WHERE x.club_id=o.club_id AND x.order_id=o.order_id
              AND (d.state IS NULL OR d.state<>'CLOSED_EVIDENCE' OR d.conflict_digest IS NOT NULL
                OR y.outcome IS NULL OR y.outcome<>'CLOSED_UNPAID' OR z.action_id IS NOT NULL
                OR EXISTS (SELECT 1 FROM wx_app_receipt extra WHERE extra.club_id=x.club_id AND extra.action_id=x.action_id
                     AND extra.outcome<>'PENDING' AND extra.receipt_key<>y.receipt_key)))
        """;

    Object prepay(long oid) {
        require(channel() instanceof LocalIsv,40203);
        require(WeChatPayStatus.basket(db,s.club(),s.user(),oid,null,true).size()==1,40907);
        return reserve(oid);
    }

    Map<String,Object> reserve(long oid) {
        checkAge(s.user());
        var o=order(oid,true);
        require("WAIT_PAY".equals(o.get("order_status")) && db.find("""
            SELECT 1 FROM trd_order WHERE club_id=? AND order_id=? AND created_at>UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE
            """,s.club(),oid)!=null,40907);
        require(db.find("SELECT 1 "+StoreController.ADMITTED+" AND sk.sku_id=? AND p.purchase_mode='NORMAL' FOR SHARE",
            s.club(),s.client(),o.get("sku_id"))!=null,40320);
        var active=db.find("SELECT attempt_no FROM payment_attempt WHERE club_id=? AND order_id=? AND occupied=1 FOR UPDATE",s.club(),oid);
        String attempt;
        if(active!=null) {
            // Reuse the existing confirmation cursor, never relaunch a pending channel instruction.
            return status(active.get("attempt_no").toString(),null);
        } else {
            require(db.find("SELECT 1 FROM trd_order o WHERE o.club_id=? AND o.order_id=? "+
                NO_OPEN_PAY_SQL+" FOR UPDATE",s.club(),oid)!=null,40907);
            // Reprice an already-created order without treating it as new business.
            Quote q=quoteFor(s.user(),new Item(num(o,"sku_id"),Math.toIntExact(num(o,"quantity")),
                o.get("primary_player_profile_id")==null?null:num(o,"primary_player_profile_id"),false,null,false,
                Checkout.parseIds(o.get("addons")),null),s.client(),false);
            require(q.configVersion()==num(o,"config_version") && q.receiver().equals(o.get("receiver_ref"))
                && db.number("SELECT max_profit_sharing_bps FROM club_payment_sub_merchant WHERE club_id=?",s.club())
                  >=num(o,"platform_fee_rate_bps"),40203);
            require(s.client().equals(o.get("client_type")) && q.payAmountCents()==num(o,"total_amount_cents"),40907);
            attempt="P"+id();
            long action=action(o,"PAY",attempt,null,num(o,"pay_amount_cents"),false);
            db.update("""
                INSERT INTO payment_attempt(club_id,order_id,action_id,attempt_no,amount_cents,state)
                VALUES(?,?,?,?,?,'PENDING_CONFIRM')
                """,s.club(),oid,action,attempt,num(o,"pay_amount_cents"));
        }
        var data=status(attempt,null);
        data.putAll(channel().launch(new WeChatIsv.Instruction("PAY",attempt,num(o,"pay_amount_cents"),
            num(o,"config_version"),o.get("receiver_ref").toString(),null)));
        return data;
    }
    Map<String,Object> status(String attempt,Long orderId) {
        var data=db.find("""
            SELECT a.order_id orderId,a.attempt_no paymentAttemptId,a.state attemptState,o.order_status orderStatus,a.amount_cents amountCents,
              NOT EXISTS (SELECT 1 FROM wx_app_attempt x WHERE x.club_id=a.club_id AND x.order_id=a.order_id) localEligible,
              (a.state IN ('CLOSED_UNPAID','FAILED_PRE_SEND') AND o.order_status='WAIT_PAY'
                AND o.created_at>UTC_TIMESTAMP(3)-INTERVAL 15 MINUTE
                """+NO_OPEN_PAY_SQL+"""
                AND NOT EXISTS(
                SELECT 1 FROM payment_attempt b WHERE b.club_id=a.club_id AND b.order_id=a.order_id AND b.occupied=1)) canRetryPay
            FROM payment_attempt a JOIN trd_order o USING(club_id,order_id)
            WHERE a.club_id=? AND o.customer_user_id=? AND (? IS NULL OR BINARY a.attempt_no=BINARY ?) AND (? IS NULL OR a.order_id=?)
            ORDER BY a.occupied DESC,a.created_at DESC,a.attempt_no DESC LIMIT 1
            """,s.club(),s.user(),attempt,attempt,orderId,orderId);
        boolean local=gateway.orElse(null) instanceof LocalIsv;
        if(data==null) {
            require(orderId!=null && attempt==null,40400);
            return WeChatPayStatus.initial(db,s.club(),s.user(),orderId,gateway.orElse(null));
        }
        boolean eligible=flag(data,"localEligible");
        data.remove("localEligible");
        data.put("canRetryPay",flag(data,"canRetryPay") && (!local || eligible));
        data.put("localConfirmation",local && eligible);
        data.put("nextPollAfterMs","PENDING_CONFIRM".equals(data.get("attemptState"))?2000:0);
        return WeChatPayStatus.decorate(db,s.club(),s.user(),data,gateway.orElse(null));
    }

    Object confirm(String attempt,String state,long amount) {
        require(channel() instanceof LocalIsv,40907);
        var info=status(attempt,null);
        long oid=num(info,"orderId");
        var o=order(oid,true);
        rejectLocalOverride(s.club(),oid);
        var a=db.one("""
            SELECT a.state,a.amount_cents,a.action_id,f.config_version,f.receiver_ref FROM payment_attempt a
            JOIN fin_action f USING(club_id,order_id,action_id) WHERE a.club_id=? AND a.order_id=? AND a.attempt_no=? FOR UPDATE
            """,s.club(),oid,attempt);
        require(amount==num(a,"amount_cents") && amount==num(o,"pay_amount_cents") &&
            num(a,"config_version")==num(o,"config_version") && o.get("receiver_ref").equals(a.get("receiver_ref")),40907);
        if(state.equals(a.get("state"))) return info;
        require("PENDING_CONFIRM".equals(a.get("state")) && "WAIT_PAY".equals(o.get("order_status")),40907);
        boolean paid=state.equals("PAID_CONFIRMED");
        if(paid) checkAge(s.user());
        db.update("UPDATE payment_attempt SET state=? WHERE club_id=? AND attempt_no=?",state,s.club(),attempt);
        db.update("UPDATE fin_action SET state=?,channel_no=? WHERE club_id=? AND action_id=?",
            paid?"SUCCESS":"CLOSED",paid?"LOCAL"+attempt:null,s.club(),a.get("action_id"));
        if(paid) {
            LocalDateTime time=db.jdbcTime();
            var lock=db.find("""
                SELECT lock_id,cs_staff_id FROM cs_boss_lock_record WHERE club_id=? AND boss_user_id=?
                 AND locked_at<=? AND expire_at>? AND lock_status IN ('ACTIVE','EXPIRED')
                 ORDER BY locked_at DESC LIMIT 1 FOR UPDATE
                """,s.club(),s.user(),time,time);
            db.update("""
                UPDATE trd_order SET paid_at=?,paid_attempt_no=?,paid_config_version=?,channel_trade_no=?,
                  attribution_cs_staff_id=?,attribution_lock_id=?,order_status='WAIT_GRAB' WHERE club_id=? AND order_id=?
                """,time,attempt,a.get("config_version"),"LOCAL"+attempt,lock==null?null:lock.get("cs_staff_id"),
                lock==null?null:lock.get("lock_id"),s.club(),oid);
            if(lock!=null) {
                db.update("UPDATE cs_boss_lock_record SET matched_order_count=matched_order_count+1,matched_pay_cents=matched_pay_cents+? WHERE club_id=? AND lock_id=?",
                    amount,s.club(),lock.get("lock_id"));
                performance(oid,lock.get("cs_staff_id"),lock.get("lock_id"),amount,0);
            }
        }
        return status(attempt,null);
    }
    void performance(long oid,Object staff,Object lock,long cents,long refund) {
        db.update("""
            INSERT INTO cs_performance_ledger(perf_id,club_id,cs_staff_id,order_id,refund_id,lock_id,event_type,amount_delta_cents,idempotency_key)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,id(),s.club(),staff,oid,refund,lock,refund==0?"ORDER_PAID":"REFUND_DEDUCT",cents,oid+":"+refund);
    }
}
