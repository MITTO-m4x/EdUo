package app.madar.phone;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Source-level locale regression checks; no Android runtime or network required. */
public final class EnglishTextTest {
    private static int checks;
    private static void ok(boolean value, String message) {
        if (!value) throw new AssertionError(message); checks++;
    }
    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
    public static void main(String[] args) throws Exception {
        List<Path> paths = new ArrayList<>();
        paths.add(Paths.get("README.md"));
        for (String root : new String[]{"app/src", "tests", "docs"}) {
            try(Stream<Path> stream=Files.walk(Paths.get(root))) {
                stream.filter(Files::isRegularFile).forEach(paths::add);
            }
        }
        for(Path path:paths) {
            String content=new String(Files.readAllBytes(path),StandardCharsets.UTF_8);
            ok(content.codePoints().noneMatch(cp -> Character.UnicodeScript.of(cp)==Character.UnicodeScript.ARABIC),
                "Non-English authored text in "+path);
            ok(!content.contains("MITTO-m4x/"+"EduO"),"Old repository link in "+path);
        }
        String ui=read("app/src/main/java/app/madar/phone/MainActivity.java");
        ok(ui.contains("setLocale(Locale.ENGLISH)"),"English app locale missing");
        ok(ui.contains("setLayoutDirection(Locale.ENGLISH)"),"English configuration direction missing");
        ok(!ui.contains("LAYOUT_DIRECTION_RTL"),"RTL application layout remains");
        ok(ui.contains("LAYOUT_DIRECTION_LTR"),"LTR application layout missing");
        for(String label:new String[]{"Settings","Folder","New chat","Device info","Apps","Files","Allow once","Deny","Send","Stop"})
            ok(ui.contains("\""+label+"\""),"Missing English label: "+label);
        String manifest=read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("android:label=\"Madar\""),"App label differs from project name");
        ok(manifest.contains("android:supportsRtl=\"false\""),"English layout flag missing");
        ok(manifest.contains("@xml/locales_config"),"Locale declaration missing");
        ok(read("app/src/main/res/xml/locales_config.xml").contains("android:name=\"en\""),"English locale missing");
        ok(read("settings.gradle").contains("rootProject.name = 'Madar'"),"Project name mismatch");
        String gradle=read("app/build.gradle"), build=read("build.sh");
        ok(gradle.contains("versionCode 2; versionName '0.1.1'"),"Gradle version mismatch");
        ok(build.contains("--version-code 2 --version-name 0.1.1"),"APK build version mismatch");
        String agent=read("app/src/main/java/app/madar/phone/AgentSession.java");
        ok(agent.contains("Reply in English by default"),"Default response language mismatch");
        ok(Config.defaults("demo").displayName().equals("Offline demo"),"Demo profile label mismatch");
        System.out.println("EnglishTextTest: "+checks+" checks passed");
    }
}
