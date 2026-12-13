import com.android.manifmerger.ManifestMerger2;
import com.android.manifmerger.ManifestSystemProperty;
import com.android.manifmerger.MergingReport;
import com.android.utils.StdLogger;
import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

// Offline review tool only. Never loads SDK bytecode or builds an APK. A successful audit does NOT release a channel.
public final class PushManifestAudit {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String APP = "cn.zhanxingge.club";

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }

    private static Document parse(byte[] xml) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    }

    private static List<Element> nodes(Document document, String tag) {
        NodeList found = document.getElementsByTagName(tag);
        List<Element> result = new ArrayList<>();
        for (int i = 0; i < found.getLength(); i++) result.add((Element)found.item(i));
        return result;
    }

    private static Set<String> names(Document document, String tag) {
        Set<String> result = new TreeSet<>();
        for (var element : nodes(document, tag)) result.add(element.getAttributeNS(ANDROID, "name"));
        return result;
    }

    public static void main(String[] args) throws Exception {
        require(args.length == 2, "Run from android-app with regular release manifest and offline AAR directory");
        require(Files.readString(Path.of("app/build.gradle.kts")).contains("check(!pushLive)"), "Missing release veto");
        var work = Files.createTempDirectory("push-manifest-review-");
        try {
            var release = parse(Files.readAllBytes(Path.of(args[0])));
            var sdk = nodes(release, "uses-sdk");
            require(APP.equals(release.getDocumentElement().getAttribute("package")) && sdk.size() == 1
                    && "26".equals(sdk.getFirst().getAttributeNS(ANDROID, "minSdkVersion"))
                    && "35".equals(sdk.getFirst().getAttributeNS(ANDROID, "targetSdkVersion")), "Wrong baseline");
            require(!names(release, "uses-permission").contains("android.permission.POST_NOTIFICATIONS")
                    && !names(release, "meta-data").contains("JPUSH_APPKEY"), "Not an ordinary package");
            // AGP 9: SDK overrides belong on the merger, not in the high-priority main manifest.
            release.getDocumentElement().removeChild(sdk.getFirst());
            Path main = work.resolve("base.xml");
            var transform = TransformerFactory.newInstance();
            transform.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            transform.newTransformer().transform(new DOMSource(release), new StreamResult(main.toFile()));
            var merger = ManifestMerger2.newMerger(main.toFile(), new StdLogger(StdLogger.Level.ERROR),
                            ManifestMerger2.MergeType.APPLICATION)
                    .setNamespace(APP)
                    .setOverride(ManifestSystemProperty.Document.PACKAGE, APP)
                    .setOverride(ManifestSystemProperty.UsesSdk.MIN_SDK_VERSION, "26")
                    .setOverride(ManifestSystemProperty.UsesSdk.TARGET_SDK_VERSION, "35")
                    .withFeatures(ManifestMerger2.Invoker.Feature.REMOVE_TOOLS_DECLARATIONS)
                    .addFlavorAndBuildTypeManifest(Path.of("app/src/pushLive/AndroidManifest.xml").toFile());
            for (String key : List.of("JPUSH_APPKEY", "JPUSH_CHANNEL", "HUAWEI_APPID", "HONOR_APPID",
                    "VIVO_APPID", "VIVO_APPKEY", "XIAOMI_APPID", "XIAOMI_APPKEY", "OPPO_APPID", "OPPO_APPKEY", "OPPO_APPSECRET")) {
                String prefix = key.startsWith("XIAOMI") ? "MI-" : key.startsWith("OPPO") ? "OP-" : "";
                merger.setPlaceHolderValue(key, prefix + "INERT_" + key);
            }

            var pins = Files.readAllLines(Path.of("verification/push/artifacts.sha256"));
            require(pins.size() == 30, "Review dependency set");
            var expected = new HashSet<String>();
            for (var pin : pins) {
                var fields = pin.split(" ");
                var id = fields[0].split(":");
                String file = id[1] + "-" + id[2] + ".aar";
                require(file.matches("[a-z_0-9.-]+[.]aar") && expected.add(file), "Invalid pin");
                var aar = Path.of(args[1]).resolve(file);
                var sha = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(aar));
                require(HexFormat.of().formatHex(sha).equals(fields[1]), "Artifact mismatch: " + file);
                try (var zip = new ZipFile(aar.toFile())) {
                    var manifest = work.resolve(file + ".xml");
                    try (var stream = zip.getInputStream(zip.getEntry("AndroidManifest.xml"))) {
                        Files.copy(stream, manifest);
                    }
                    merger.addLibraryManifest(manifest.toFile());
                }
            }
            try (var files = Files.list(Path.of(args[1]))) {
                require(files.filter(f -> f.toString().endsWith(".aar")).count() == expected.size(), "Unexpected AAR");
            }
            var result = merger.merge();
            require(result.getResult() != MergingReport.Result.ERROR, "Manifest merge failed");
            var document = result.getMergedDocument(MergingReport.MergedManifestKind.MERGED);
            require(!document.contains("${"), "Unresolved placeholder");
            var merged = parse(document.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            inspect(release, merged);
        } finally {
            try (var files = Files.list(work)) {
                for (var file : files.toList()) Files.delete(file);
            }
            Files.delete(work);
        }
    }

    private static void inspect(Document baseline, Document merged) {
        var permissions = names(merged, "uses-permission");
        for (String denied : List.of("ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
                "READ_PHONE_STATE", "QUERY_ALL_PACKAGES", "ACCESS_WIFI_STATE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE")) {
            require(!permissions.contains("android.permission." + denied), "Unexpected permission: " + denied);
        }
        var data = new HashMap<String, String>();
        for (var entry : nodes(merged, "meta-data")) data.put(entry.getAttributeNS(ANDROID, "name"), entry.getAttributeNS(ANDROID, "value"));
        require("false".equals(data.get("push_kit_auto_init_enabled")), "HMS auto-init");
        require(data.keySet().containsAll(Set.of("com.huawei.hms.client.appid", "com.hihonor.push.app_id",
                "XIAOMI_APPID", "XIAOMI_APPKEY", "OPPO_APPID", "OPPO_APPKEY", "OPPO_APPSECRET",
                "com.vivo.push.api_key", "com.vivo.push.app_id", "JPUSH_APPKEY")), "Missing channel declaration");
        var services = names(merged, "service");
        var receivers = names(merged, "receiver");
        for (var type : List.of("JHonorService", "PluginHuaweiPlatformsService", "PluginOppoPushService")) {
            require(services.contains("cn.jpush.android.service." + type), "Missing OEM service");
        }
        for (var type : List.of("PluginXiaomiPlatformsReceiver", "PluginVivoMessageReceiver")) {
            require(receivers.contains("cn.jpush.android.service." + type), "Missing OEM receiver");
        }
        var providers = names(merged, "provider");
        providers.removeAll(names(baseline, "provider"));
        var direct = new TreeSet<String>();
        for (var kind : List.of("provider", "service", "receiver", "activity")) {
            var prior = names(baseline, kind);
            var added = nodes(merged, kind).stream().filter(n -> !prior.contains(n.getAttributeNS(ANDROID, "name"))).toList();
            for (var component : added) {
                if ("true".equals(component.getAttributeNS(ANDROID, "directBootAware"))) direct.add(component.getAttributeNS(ANDROID, "name"));
            }
            System.out.println(kind + " added=" + added.size() + " exported=" +
                    added.stream().filter(n -> "true".equals(n.getAttributeNS(ANDROID, "exported"))).count());
        }
        require(providers.equals(Set.of("cn.jpush.android.service.DataProvider", "com.huawei.hms.support.api.push.PushProvider",
                "com.xiaomi.push.service.logupload.LogUploadFileProvider")), "Provider set changed: review required");
        require(direct.equals(Set.of("com.huawei.hms.support.api.push.PushMsgReceiver", "com.huawei.hms.support.api.push.PushReceiver",
                "com.huawei.hms.support.api.push.service.HmsMsgService", "com.heytap.msp.push.service.DataMessageReceivingService")),
                "Direct-boot set changed: review required");
        System.out.println("BLOCKED: 3 SDK providers, 4 direct-boot components. Static manifests do not demonstrate consent or delivery.");
    }
}
