package cn.cangshuo.delta;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import static cn.cangshuo.delta.Api.*;
import static cn.cangshuo.delta.PlatformCatalogService.*;

@RestController
@RequestMapping("/platform-api/v1/ops/catalog")
class PlatformCatalogController {
    private final PlatformSession web;
    private final PlatformCatalogService catalog;
    private final PlatformCatalogMedia media;
    PlatformCatalogController(PlatformSession web,PlatformCatalogService catalog,PlatformCatalogMedia media) {
        this.web=web; this.catalog=catalog; this.media=media;
    }

    record Change<T>(String currentPassword,@Positive Long id,@Pattern(regexp="[0-9a-f]{64}") String version,
                     @NotNull Boolean remove,@Valid T value) {
        @Override public String toString(){return "[catalog command]";}
    }

    private static final String RESOURCES="/{clubId}/{kind:products|categories|banners|news|assets|invites}";

    @GetMapping("/clubs") @PlatformAccess("A3-B.read")
    Api<?> clubs(@RequestParam(defaultValue="1") int page) {
        return web.read("catalog.clubs",()->catalog.clubs(page));
    }
    @GetMapping(RESOURCES) @PlatformAccess("A3-B.read")
    Api<?> list(@PathVariable long clubId,@PathVariable String kind,@RequestParam(defaultValue="1") int page) {
        return web.read("catalog."+clubId+"."+kind,()->{
            catalog.authorize(clubId,false);
            return catalog.page(clubId,kind,page);
        });
    }
    @GetMapping(RESOURCES+"/{id}") @PlatformAccess("A3-B.read")
    Api<?> detail(@PathVariable long clubId,@PathVariable String kind,@PathVariable long id) {
        require(id>0,40000);
        return web.read("catalog."+clubId+"."+kind+"."+id,()->{
            catalog.authorize(clubId,false);
            return kind.equals("assets")?media.preview(clubId,id):catalog.detail(clubId,kind,id);
        });
    }
    @GetMapping("/{clubId}/storefront") @PlatformAccess("A3-B.read")
    Api<?> storefront(@PathVariable long clubId) {
        return web.read("catalog."+clubId+".storefront",()->{
            catalog.authorize(clubId,false);
            return catalog.detail(clubId,"storefront",clubId);
        });
    }

    private Api<?> save(long club,String kind,Change<?> input) {
        require(input.remove()!=null && input.remove()==(input.value()==null)
            && (input.id()==null)==(input.version()==null) && (!input.remove() || input.id()!=null),40000);
        String target="catalog."+club+"."+kind+"."+Objects.toString(input.id(),"new");
        // The password is never a member of the immutable, replayable command.
        var command=new Command(club,kind,input.id(),input.version(),input.remove(),input.value());
        return web.confirmedWrite(target,command,input.currentPassword(),
            ()->catalog.authorize(club,true),()->catalog.apply(command));
    }
    @PostMapping("/{clubId}/products") @PlatformAccess("A3-B.write")
    Api<?> products(@PathVariable long clubId,@Valid @RequestBody Change<Product> input){
        return save(clubId,"products",input);
    }
    @PostMapping("/{clubId}/categories") @PlatformAccess("A3-B.write")
    Api<?> categories(@PathVariable long clubId,@Valid @RequestBody Change<Category> input){
        return save(clubId,"categories",input);
    }
    @PostMapping("/{clubId}/banners") @PlatformAccess("A3-B.write")
    Api<?> banners(@PathVariable long clubId,@Valid @RequestBody Change<Banner> input){
        return save(clubId,"banners",input);
    }
    @PostMapping("/{clubId}/news") @PlatformAccess("A3-B.write")
    Api<?> news(@PathVariable long clubId,@Valid @RequestBody Change<News> input){
        return save(clubId,"news",input);
    }
    @PostMapping("/{clubId}/storefront") @PlatformAccess("A3-B.write")
    Api<?> storefront(@PathVariable long clubId,@Valid @RequestBody Change<Store> input){
        require(Objects.equals(input.id(),clubId) && !Boolean.TRUE.equals(input.remove()),40000);
        return save(clubId,"storefront",input);
    }
    @PostMapping("/{clubId}/invites") @PlatformAccess("A3-B.write")
    Api<?> invites(@PathVariable long clubId,@Valid @RequestBody Change<Invite> input){
        return save(clubId,"invites",input);
    }

    record Upload(String currentPassword,@NotBlank @Size(max=64) String label,
                  @NotBlank @Pattern(regexp="image/png|image/jpeg|audio/wav") String mime,
                  @NotBlank @Size(max=900000) String base64) {
        @Override public String toString(){return "[asset upload]";}
    }
    @PostMapping("/{clubId}/assets") @PlatformAccess("A3-B.write")
    Api<?> assets(@PathVariable long clubId,@Valid @RequestBody Upload input) {
        var intent=List.of(clubId,input.label(),input.mime(),GovernanceKeys.sha(input.base64()));
        return web.confirmedWrite("catalog."+clubId+".assets",intent,input.currentPassword(),
            ()->catalog.authorize(clubId,true),()->media.upload(clubId,input));
    }
    record Disclosure(String currentPassword,@NotNull @PositiveOrZero Long revision,
                      @NotNull Boolean withdraw,@NotNull Boolean redacted,
                      @Pattern(regexp="image/png|image/jpeg") String mime,@Size(max=900000) String base64,
                      @NotBlank @Pattern(regexp="[a-f0-9]{64}") String version) {
        @Override public String toString(){return "[dedicated public disclosure copy]";}
    }
    @PostMapping("/{clubId}/disclosure") @PlatformAccess("A3-B.write")
    Api<?> disclosure(@PathVariable long clubId,@Valid @RequestBody Disclosure input) {
        var intent=List.of(clubId,input.revision(),input.withdraw(),input.redacted(),input.version(),
            Objects.toString(input.mime(),""),GovernanceKeys.sha(Objects.toString(input.base64(),"")));
        return web.confirmedWrite("catalog."+clubId+".disclosure",intent,input.currentPassword(),
            ()->catalog.authorize(clubId,true),()->{
                catalog.checkVersion(clubId,"storefront",clubId,input.version());
                return media.disclose(clubId,input);
            });
    }
}
