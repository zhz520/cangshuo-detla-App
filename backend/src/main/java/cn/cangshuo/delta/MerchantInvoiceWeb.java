package cn.cangshuo.delta;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Access.Scope.MERCHANT;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.MerchantOperationsController.grant;

@RestController
@RequestMapping("/merchant-api/v1/web/invoices")
class MerchantInvoiceWeb {
    private final Db db;
    private final Session s;
    private final InvoiceApplications applications;
    MerchantInvoiceWeb(Db db,Session s,InvoiceApplications applications) {
        this.db=db;this.s=s;this.applications=applications;
    }

    @GetMapping @Access(value=MERCHANT,permission="finance.read")
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> list(@RequestParam(defaultValue="1") int page) {
        require("MERCHANT_WEB".equals(s.client()),40302);
        grant(db,s,false,"finance.read");
        return applications.list(page);
    }

    @PostMapping @Access(value=MERCHANT,permission="finance.read",write=true)
    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Api<?> apply(@RequestBody JsonNode body) {
        require("MERCHANT_WEB".equals(s.client()),40302);
        // Writes locks and rechecks active owner + finance.read before even returning a previous result.
        return applications.apply(body);
    }
}
