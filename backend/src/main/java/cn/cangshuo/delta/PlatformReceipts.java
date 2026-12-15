package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.*;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.Db.*;
import static cn.cangshuo.delta.PlatformMoney.*;
import static cn.cangshuo.delta.GovernanceKeys.sha;

/** Private raster copies only. No public path, filename, active document or arbitrary URL.
 * Distinct original and normalized digests; the latter changes if storage is altered. */
@Component
class FinanceDocuments {
    record Upload(String mime,String file,String reference,String amountCents,JsonNode checked) {
        @Override public String toString(){return "Private document [redacted]";}
    }
    record Copy(byte[] source,byte[] stored,String ref,long amount) {
        @Override public String toString(){return "Private document [redacted]";}
        Object intent(){return List.of(hex(source),hex(stored),ref,Long.toString(amount));}
    }
    private final Db db;
    private final PlatformSession web;
    FinanceDocuments(Db db,PlatformSession web){this.db=db;this.web=web;}

    static String hex(byte[] content) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));}
        catch(NoSuchAlgorithmException e){throw fail(50300);}
    }
    static Copy decode(Upload upload) {
        require(upload!=null && upload.checked()!=null && upload.checked().isBoolean()
            && upload.checked().booleanValue() && upload.reference()!=null
            && upload.reference().matches("[A-Z0-9]{8,48}")
            && ("image/png".equals(upload.mime())||"image/jpeg".equals(upload.mime())),40000);
        require(upload.file()!=null && upload.file().length()<=1_398_104,41300);
        byte[] source=Base64.getDecoder().decode(upload.file());
        require(source.length<=1_048_576,41300);
        require(source.length>=100 && Base64.getEncoder().encodeToString(source).equals(upload.file()),40000);
        return new Copy(source,normalized(source,upload.mime()),sha(upload.reference()),identifier(upload.amountCents()));
    }
    static byte[] normalized(byte[] source,String mime) {
        try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
            var it=ImageIO.getImageReaders(stream);
            require(it.hasNext(),40000);
            var reader=it.next();
            try {
                require(("image/"+reader.getFormatName().toLowerCase(Locale.ROOT)).equals(mime),40000);
                reader.setInput(stream,true,true);
                int w=reader.getWidth(0),h=reader.getHeight(0);
                require(w>=160 && h>=160 && w<=3500 && h<=3500 && (long)w*h<=4_500_000,40000);
                var copy=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                var g=copy.createGraphics();
                try {g.drawImage(reader.read(0),0,0,Color.WHITE,null);}
                finally {g.dispose();}
                var out=new ByteArrayOutputStream();
                try(var streamOut=new MemoryCacheImageOutputStream(out)) {
                    require(ImageIO.write(copy,"jpeg",streamOut),40000);
                }
                require(out.size()<=1_048_576,41300);
                return out.toByteArray();
            } finally { reader.dispose(); }
        } catch(IOException|IllegalArgumentException e){throw fail(40000);}
    }
    long retain(String purpose,long club,long target,long expected,Copy copy) {
        require(copy.amount()==expected && expected>0,40907);
        long document=id();
        boolean invoice="INVOICE".equals(purpose);
        db.update("""
            INSERT INTO pcf_document(document_id,purpose,club_id,invoice_id,claim_id,registered_by,actor_revision,
                amount_cents,reference_digest,source_digest,stored_digest,content)
            VALUES(?,?,?,?,?,?,?,?,UNHEX(?),UNHEX(?),UNHEX(?),?)
            """,document,purpose,club,invoice?target:null,invoice?null:target,web.actor(),web.revision(),expected,
            copy.ref(),hex(copy.source()),hex(copy.stored()),copy.stored());
        return document;
    }
    Object fetch(long target,String purpose) {
        var entry=db.one("SELECT d.content,LOWER(HEX(d.stored_digest)) digest FROM pcf_document d "+
            ("INVOICE".equals(purpose)?
                "JOIN ops_invoice_request i ON i.request_id=d.invoice_id AND i.club_id=d.club_id WHERE i.request_id=?":
                "JOIN merchant_promo_request i ON i.request_id=d.claim_id AND i.club_id=d.club_id WHERE i.request_id=?")+
            " AND d.purpose=? FOR SHARE",target,purpose);
        byte[] bytes=(byte[])entry.get("content");
        String digest=hex(bytes);
        require(digest.equals(entry.get("digest")),40907);
        return Map.of("file",Base64.getEncoder().encodeToString(bytes),"digest",digest,"mime","image/jpeg");
    }
}

@RestController
@RequestMapping("/platform-api/v1/ops/finance")
class PlatformReceipts {
    private final Db db;
    private final PlatformSession web;
    private final InvoiceBasis invoices;
    private final FinanceDocuments docs;
    PlatformReceipts(Db db,PlatformSession web,InvoiceBasis invoices,FinanceDocuments docs) {
        this.db=db; this.web=web; this.invoices=invoices; this.docs=docs;
    }
    record Decision(JsonNode approve,JsonNode discountReviewed,String reason) {}
    private Map<String,Object> locked(long request,boolean check) {
        var row=db.one("""
            SELECT club_id,submitted_by,period,gross_cents,discount_cents,amount_cents,LOWER(HEX(basis_digest)) digest
            FROM ops_invoice_request WHERE request_id=? FOR UPDATE
            """,request);
        if(check) {
            var basis=invoices.quote(num(row,"club_id"),num(row,"submitted_by"),(String)row.get("period"));
            require(basis.digest().equals(row.get("digest")) && basis.amount()==num(row,"amount_cents")
                && basis.gross()==num(row,"gross_cents") && basis.discount()==num(row,"discount_cents"),40906);
        }
        return row;
    }

    @PostMapping("/invoices/{request}/review") @PlatformAccess("A6.approve")
    Api<?> review(@PathVariable long request,@RequestBody Confirm<Decision> input) {
        var decision=input.terms();
        require(decision.approve()!=null && decision.approve().isBoolean(),40000);
        boolean approve=decision.approve().booleanValue();
        require(!approve || decision.discountReviewed()!=null && decision.discountReviewed().isBoolean()
            && decision.discountReviewed().booleanValue(),40000);
        String reason=reason(decision.reason());
        return web.confirmedWrite("invoice-review:"+request,decision,input.currentPassword(),()->{
            var row=locked(request,approve);
            long club=num(row,"club_id");
            String period=(String)row.get("period");
            invoices.unaccepted(club,period);
            require(db.find("""
                SELECT 1 FROM ops_proposal p LEFT JOIN ops_review r USING(proposal_id)
                WHERE p.scope='INVOICE' AND p.target_id=? AND (r.decision='APPROVED' OR
                    (r.proposal_id IS NULL AND p.created_at>UTC_TIMESTAMP(3)-INTERVAL 24 HOUR)) FOR SHARE
                """,request)==null,40907);
            db.update("""
                INSERT INTO pcf_invoice_review(request_id,club_id,period,basis_digest,actor,actor_revision,outcome,reason)
                VALUES(?,?,?,UNHEX(?),?,?,?,?)
                """,request,club,period,row.get("digest"),web.actor(),web.revision(),approve?"APPROVED":"REJECTED",reason);
            return Map.of("state",approve?"AWAITING_TAX_PROVIDER":"REJECTED");
        });
    }
    @PostMapping("/invoices/{request}/register") @PlatformAccess("A6.write")
    Api<?> register(@PathVariable long request,@RequestBody Confirm<FinanceDocuments.Upload> input) {
        var copy=FinanceDocuments.decode(input.terms());
        return web.confirmedWrite("invoice-file:"+request,copy.intent(),input.currentPassword(),()->{
            var row=locked(request,true);
            require(db.find("""
                SELECT 1 FROM pcf_invoice_review WHERE request_id=? AND outcome='APPROVED' FOR SHARE
                """,request)!=null || db.find("""
                SELECT 1 FROM ops_proposal p JOIN ops_review r USING(proposal_id) WHERE p.scope='INVOICE'
                  AND p.target_id=? AND r.decision='APPROVED' FOR SHARE
                """,request)!=null,40907);
            long document=docs.retain("INVOICE",num(row,"club_id"),request,num(row,"amount_cents"),copy);
            return Map.of("state","OFFLINE_DOCUMENT_REGISTERED","documentId",Long.toString(document));
        });
    }
    @GetMapping("/files/{request}") @PlatformAccess("A6.read")
    Api<?> download(@PathVariable long request) {
        return web.read("invoice-file:"+request,()->docs.fetch(request,"INVOICE"));
    }
}
