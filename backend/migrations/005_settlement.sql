CREATE TABLE IF NOT EXISTS order_contract (
    club_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    client_type VARCHAR(24) NOT NULL,
    quantity INT UNSIGNED NOT NULL,
    channel VARCHAR(24) NOT NULL DEFAULT 'WECHAT_ISV_PS',
    config_version BIGINT UNSIGNED NOT NULL,
    receiver_ref VARCHAR(96) NOT NULL,
    verified TINYINT NOT NULL DEFAULT 1,
    PRIMARY KEY (club_id,order_id),
    CHECK (quantity>0 AND channel='WECHAT_ISV_PS' AND verified=1),
    FOREIGN KEY (club_id,order_id) REFERENCES trd_order(club_id,order_id),
    FOREIGN KEY (club_id,channel,config_version,receiver_ref,verified)
      REFERENCES pay_config_version(club_id,channel,config_version,receiver_ref,is_verified)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER IF NOT EXISTS immutable_contract BEFORE UPDATE ON order_contract FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAYMENT_CONTRACT';

CREATE TRIGGER IF NOT EXISTS contract_no_delete BEFORE DELETE ON order_contract FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_PAYMENT_CONTRACT';

CREATE OR REPLACE VIEW promoter_receivable AS
SELECT club_id,promoter_id,order_id,
       GREATEST(0,SUM(IF(payout_status IN ('PAID','CREDITED_TO_REBATE'),commission_delta_cents,0))
         -SUM(commission_delta_cents)) recovery_cents
FROM fin_promoter_commission_ledger GROUP BY club_id,promoter_id,order_id;

DELIMITER $$
CREATE TRIGGER IF NOT EXISTS protect_order_price BEFORE UPDATE ON trd_order FOR EACH ROW
BEGIN
    IF NEW.club_id<>OLD.club_id OR NEW.order_id<>OLD.order_id OR NEW.customer_user_id<>OLD.customer_user_id OR
        NEW.sku_id<>OLD.sku_id OR NEW.pay_amount_cents<>OLD.pay_amount_cents OR
        NEW.platform_fee_rate_bps<>OLD.platform_fee_rate_bps OR NEW.sub_mchid<>OLD.sub_mchid THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_ORDER_PRICE';
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS protect_config BEFORE UPDATE ON pay_config_version FOR EACH ROW
BEGIN
    IF OLD.is_verified=1 AND (OLD.state<>'ACTIVE' OR NEW.state<>'RETIRED' OR
        OLD.club_id<>NEW.club_id OR OLD.config_version<>NEW.config_version OR
        BINARY OLD.receiver_ref<>BINARY NEW.receiver_ref OR BINARY OLD.app_ref<>BINARY NEW.app_ref OR
        BINARY OLD.credential_ref<>BINARY NEW.credential_ref OR OLD.operator_id<>NEW.operator_id OR
        OLD.reviewer_id<>NEW.reviewer_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='IMMUTABLE_VERIFIED_CONFIG';
    END IF;
END$$

CREATE TRIGGER IF NOT EXISTS expire_discount AFTER UPDATE ON club_tenant FOR EACH ROW
BEGIN
    DECLARE available BIGINT UNSIGNED;
    DECLARE reserved BIGINT UNSIGNED;
    DECLARE sequence_no BIGINT UNSIGNED;
    IF NEW.club_status='CLOSED' AND OLD.club_status<>'CLOSED' THEN
        SELECT available_rebate_cents,reserved_rebate_cents,version+1 INTO available,reserved,sequence_no
          FROM club_fee_rebate_account WHERE club_id=NEW.club_id FOR UPDATE;
        IF reserved>0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='40906 UNSETTLED';
        END IF;
        IF available>0 THEN
            INSERT INTO club_fee_rebate_ledger(club_id,seq,ledger_id,biz_type,idempotency_key,
              avail_delta_cents,avail_before_cents,avail_after_cents,reserved_before_cents,reserved_after_cents)
              VALUES(NEW.club_id,sequence_no,UUID_SHORT(),'CLOSE_EXPIRE',CONCAT('CLOSE:',sequence_no),
              -CAST(available AS SIGNED),available,0,0,0);
            UPDATE club_fee_rebate_account SET available_rebate_cents=0,version=sequence_no WHERE club_id=NEW.club_id;
        END IF;
    END IF;
END$$
DELIMITER ;
