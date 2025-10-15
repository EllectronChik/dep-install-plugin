package io.github.ellectronchik.tasks;

import io.github.ellectronchik.utils.AliasUtil;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.Document;

public abstract class InstallDepTask extends DefaultTask {
    private String dep;
    private String module = ":app";
    private String alias;

    private boolean implementation;
    private boolean api;
    private boolean compileOnly;
    private boolean runtimeOnly;
    private boolean testImplementation;
    private boolean testCompileOnly;
    private boolean testRuntimeOnly;
    private boolean testApi;
    private boolean annotationProcessor;
    private boolean testAnnotationProcessor;


    @Option(option = "dep", description = "Dependency coordinates in form group:artifact[:version]")
    public void setDep(String dep) { this.dep = dep; }
    @Input public String getDep() { return dep; }

    @Option(option = "module", description = "Target module (e.g. app or :app). Default :app.")
    public void setModule(String module) { this.module = module; }
    @Input public String getModule() { return module; }

    @Option(option = "alias", description = "Alias for libs.versions.toml (libraries.<alias>).")
    public void setAlias(String alias) { this.alias = alias; }
    @Input @Optional
    public String getAlias() { return alias; }

    @Option(option = "implementation", description = "Use 'implementation' configuration (default).")
    public void setImplementation(boolean implementation) { this.implementation = implementation; }
    @Input public boolean isImplementation() { return implementation; }

    @Option(option = "api", description = "Use 'api' configuration.")
    public void setApi(boolean api) { this.api = api; }
    @Input public boolean isApi() { return api; }

    @Option(option = "compileOnly", description = "Use 'compileOnly' configuration.")
    public void setCompileOnly(boolean compileOnly) { this.compileOnly = compileOnly; }
    @Input public boolean isCompileOnly() { return compileOnly; }

    @Option(option = "runtimeOnly", description = "Use 'runtimeOnly' configuration.")
    public void setRuntimeOnly(boolean runtimeOnly) { this.runtimeOnly = runtimeOnly; }
    @Input public boolean isRuntimeOnly() { return runtimeOnly; }

    @Option(option = "testImplementation", description = "Use 'testImplementation' configuration.")
    public void setTestImplementation(boolean testImplementation) { this.testImplementation = testImplementation; }
    @Input public boolean isTestImplementation() { return testImplementation; }

    @Option(option = "testCompileOnly", description = "Use 'testCompileOnly' configuration.")
    public void setTestCompileOnly(boolean testCompileOnly) { this.testCompileOnly = testCompileOnly; }
    @Input public boolean isTestCompileOnly() { return testCompileOnly; }

    @Option(option = "testRuntimeOnly", description = "Use 'testRuntimeOnly' configuration.")
    public void setTestRuntimeOnly(boolean testRuntimeOnly) { this.testRuntimeOnly = testRuntimeOnly; }
    @Input public boolean isTestRuntimeOnly() { return testRuntimeOnly; }

    @Option(option = "testApi", description = "Use 'testApi' configuration.")
    public void setTestApi(boolean testApi) { this.testApi = testApi; }
    @Input public boolean isTestApi() { return testApi; }

    @Option(option = "annotationProcessor", description = "Use 'annotationProcessor' configuration.")
    public void setAnnotationProcessor(boolean annotationProcessor) { this.annotationProcessor = annotationProcessor; }
    @Input public boolean isAnnotationProcessor() { return annotationProcessor; }

    @Option(option = "testAnnotationProcessor", description = "Use 'testAnnotationProcessor' configuration.")
    public void setTestAnnotationProcessor(boolean testAnnotationProcessor) { this.testAnnotationProcessor = testAnnotationProcessor; }
    @Input public boolean isTestAnnotationProcessor() { return testAnnotationProcessor; }

    @TaskAction
    public void run() {
        if (dep == null || dep.isBlank()) {
            throw new GradleException("Please pass --dep=group:artifact[@version|@latest|@_]");
        }

        if (this.alias == null || this.alias.isBlank()) {
            Object p = getProject().findProperty("alias");
            if (p instanceof String s && !s.isBlank()) this.alias = s;
        }

        int versionSepIdx = dep.indexOf("@");
        String depPath, depVersion;

        if (versionSepIdx != -1) {
            depPath = dep.substring(0, versionSepIdx);
            depVersion = dep.substring(versionSepIdx + 1).trim();
        } else {
            depPath = dep;
            depVersion = null;
        }

        String[] pathParts = depPath.split(":");
        if (pathParts.length != 2) {
            throw new GradleException("Bad --dep format. Use group:artifact[@version]");
        }
        String group = pathParts[0];
        String artifact = pathParts[1];

        String modulePath = normalizeModulePath(module);
        String conf = pickConfigurationOrThrow();

        String libAlias = (alias != null && !alias.isBlank()) ? alias : AliasUtil.toAlias(depPath);
        String accessor = toAccessor(libAlias);

        if (depVersion == null
                || depVersion.isBlank()
                || depVersion.equals("_")
                || depVersion.equalsIgnoreCase("latest")) {
            depVersion = fetchLatestVersionFromMavenCentral(group, artifact);
            if (depVersion == null || depVersion.isBlank()) {
                throw new GradleException("Cannot resolve latest version for " + group + ":" + artifact);
            }
            getLogger().lifecycle("Resolved latest version: {}:{}:{}",
                    group, artifact, depVersion);
        }

        Path catalogPath = getProject().file("gradle/libs.versions.toml").toPath();
        if (!Files.exists(catalogPath)) {
            throw new GradleException("Versions catalog not found: " + catalogPath);
        }
        updateVersionCatalog(catalogPath, libAlias, group, artifact, depVersion);

        Project target = getProject().getRootProject().findProject(modulePath);
        if (target == null) {
            throw new GradleException("Gradle module not found: " + modulePath);
        }

        Path buildFile = target.getBuildFile().toPath();
        if (!Files.exists(buildFile)) {
            throw new GradleException("Build file not found for " + modulePath + ": " + buildFile);
        }

        String updated = updateModuleBuildFile(buildFile, conf, accessor, group, artifact, depVersion);
        if (updated != null) {
            writeString(buildFile, updated);
            getLogger().lifecycle("Updated {}", buildFile);
        } else {
            getLogger().lifecycle("No changes required in {}", buildFile);
        }

        getProject().getGradle().getStartParameter().setRefreshDependencies(true);

        getLogger().lifecycle("Installed {}:{}:{} as {} in {} (alias: {})",
                group, artifact, depVersion, conf, modulePath, libAlias);
    }

    @Contract(pure = true)
    private static @NotNull String toAccessor(@NotNull String alias) {
        return alias.replace('-', '.');
    }

    @NotNull
    private static String normalizeModulePath(String m) {
        if (m == null || m.isBlank()) return ":app";
        if (m.startsWith(":")) return m;
        return ":" + m;
    }

    @Nullable
    private String pickConfiguration() {
        if (!noMoreThanOneType()) return null;
        if (api) return "api";
        if (compileOnly) return "compileOnly";
        if (runtimeOnly) return "runtimeOnly";
        if (testApi) return "testApi";
        if (testImplementation) return "testImplementation";
        if (testCompileOnly) return "testCompileOnly";
        if (testRuntimeOnly) return "testRuntimeOnly";
        if (annotationProcessor) return "annotationProcessor";
        if (testAnnotationProcessor) return "testAnnotationProcessor";
        return "implementation";
    }

    @NotNull
    private String pickConfigurationOrThrow() {
        String conf = pickConfiguration();
        if (conf == null) {
            throw new GradleException("Exactly one configuration must be selected. " +
                    "Pass flags like --implementation (default), --api, --compileOnly, etc.");
        }
        return conf;
    }

    private boolean noMoreThanOneType() {
        int count = 0;
        if (implementation) count++;
        if (api) count++;
        if (compileOnly) count++;
        if (runtimeOnly) count++;
        if (testImplementation) count++;
        if (testCompileOnly) count++;
        if (testRuntimeOnly) count++;
        if (testApi) count++;
        if (annotationProcessor) count++;
        if (testAnnotationProcessor) count++;

        return count <= 1;
    }

    @Nullable
    private static String fetchLatestVersionFromMavenCentral(String group, String artifact) {
        try {
            String groupPath = group.replace('.', '/');
            String artifactPath = URLEncoder.encode(artifact, StandardCharsets.UTF_8);
            String url = "https://repo1.maven.org/maven2/" + groupPath + "/" + artifactPath + "/maven-metadata.xml";

            HttpURLConnection conn = (HttpURLConnection) new URI(url).toURL().openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() != 200) {
                return null;
            }
            try (var in = conn.getInputStream()) {
                var dbf = DocumentBuilderFactory.newInstance();
                dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
                dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
                dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
                dbf.setXIncludeAware(false);
                dbf.setExpandEntityReferences(false);

                var doc = dbf.newDocumentBuilder().parse(in);
                doc.getDocumentElement().normalize();

                String release = textContent(doc, "release");
                if (release != null && !release.isBlank()) return release;

                String latest = textContent(doc, "latest");
                if (latest != null && !latest.isBlank()) return latest;

                var versions = doc.getElementsByTagName("version");
                if (versions != null && versions.getLength() > 0) {
                    return versions.item(versions.getLength() - 1).getTextContent();
                }
                return null;
            } finally {
                conn.disconnect();
            }
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private static String textContent(Document doc, String tag) {
        var list = doc.getElementsByTagName(tag);
        if (list == null || list.getLength() == 0) return null;
        return list.item(0).getTextContent();
    }

    private void updateVersionCatalog(Path catalogPath, String alias, String group, String artifact, String version) {
        String toml = readString(catalogPath);

        if (!toml.matches("(?s).*^\\s*\\[versions]\\s*.*")) {
            throw new GradleException("Section [versions] not found in " + catalogPath);
        }
        if (!toml.matches("(?s).*^\\s*\\[libraries]\\s*.*")) {
            throw new GradleException("Section [libraries] not found in " + catalogPath);
        }

        String versionsSection = extractSection(toml, "versions");
        String librariesSection = extractSection(toml, "libraries");

        String newVersions = upsertVersionEntry(versionsSection, alias, version);
        String newLibraries = upsertLibraryEntry(librariesSection, alias, group, artifact);

        String result = replaceSection(toml, "versions", newVersions);
        result = replaceSection(result, "libraries", newLibraries);

        if (!Objects.equals(result, toml)) {
            writeString(catalogPath, result);
            getLogger().lifecycle("Updated {}", catalogPath);
        } else {
            getLogger().lifecycle("No changes required in {}", catalogPath);

        }
    }

    private static final Pattern SECTION_PATTERN = Pattern.compile(
            "(?ms)^\\s*\\[(?<name>[^]]+)]\\s*(?<body>.*?)(?=^\\s*\\[[^]]+]|\\z)");

    @NotNull
    private static String extractSection(String toml, String name) {
        Matcher m = SECTION_PATTERN.matcher(toml);
        while (m.find()) {
            if (m.group("name").trim().equals(name)) {
                return m.group(0);
            }
        }
        return "";
    }

    @NotNull
    private static String replaceSection(String toml, String name, String newSection) {
        Matcher m = SECTION_PATTERN.matcher(toml);
        StringBuilder sb = new StringBuilder();
        boolean replaced = false;
        while (m.find()) {
            if (m.group("name").trim().equals(name)) {
                m.appendReplacement(sb, Matcher.quoteReplacement(newSection));
                replaced = true;
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        if (!replaced) throw new GradleException("Section [" + name + "] not found in TOML");
        return sb.toString();
    }

    @NotNull
    private static String upsertVersionEntry(String versionSection, String alias, String version) {
        String key = alias + "-version";
        Pattern p = Pattern.compile("(?m)^\\s*" + Pattern.quote(key) + "\\s*=\\s*\"[^\"]*\"\\s*$");
        Matcher m = p.matcher(versionSection);
        String replacement = key + " = \"" + version + "\"";
        if (m.find()) {
            return m.replaceAll(replacement);
        } else {
            if (!versionSection.endsWith("\n")) versionSection += "\n";
            return versionSection + replacement + "\n";
        }
    }

    @NotNull
    private static String upsertLibraryEntry(String librariesSection, String alias, String group, String artifact) {
        String desired = alias + " = { module = \"" + group + ":" + artifact + "\", version.ref = \"" + alias + "-version\" }";

        Pattern p = Pattern.compile("(?ms)^\\s*" + Pattern.quote(alias) + "\\s*=\\s*\\{[^}]*}\\s*$");
        Matcher m = p.matcher(librariesSection);
        if (m.find()) {
            return m.replaceAll(desired);
        } else {
            if (!librariesSection.endsWith("\n")) librariesSection += "\n";
            return librariesSection + desired + "\n";
        }
    }

    @Nullable
    private static String updateModuleBuildFile(Path buildFile, String conf, String aliasAccessor,
                                                String group, String artifact, String version) {
        String text = readString(buildFile);
        String original = text;

        Pattern aliasLine = Pattern.compile("(?m)^\\s*" + Pattern.quote(conf)
                + "\\s*\\(\\s*libs\\." + Pattern.quote(aliasAccessor) + "\\s*\\)\\s*");
        if (aliasLine.matcher(text).find()) {
            return null;
        }

        String qa = Pattern.quote(group) + ":" + Pattern.quote(artifact) + ":";
        Pattern literal = Pattern.compile("(?m)^\\s*"
                + Pattern.quote(conf)
                + "\\s*\\(\\s*(['\"])(" + qa + ")([^'\"]+)(['\"])\\s*\\)");

        Matcher lm = literal.matcher(text);
        boolean replacedAny = false;
        StringBuilder sb = new StringBuilder();
        while (lm.find()) {
            String quote = lm.group(1);
            String ga = lm.group(2);
            lm.appendReplacement(sb, Matcher.quoteReplacement(conf + "(" + quote + ga + version + quote + ")"));
            replacedAny = true;
        }
        lm.appendTail(sb);
        if (replacedAny) {
            return sb.toString();
        }

        String call = "libs." + aliasAccessor;
        String line = "    " + conf + "(" + call + ")\n";

        Pattern depsBlock = Pattern.compile("(?ms)dependencies\\s*\\{(.*?)}");
        Matcher dm = depsBlock.matcher(text);

        if (dm.find()) {
            int insertPos = dm.end() - 1;
            String prefix = text.substring(0, insertPos);
            String suffix = text.substring(insertPos);
            text = prefix + "\n" + line + suffix;
            return text;
        }

        String deps =
                "\n\ndependencies {\n" +
                        line +
                        "}\n";
        return original + deps;

    }

    private static String readString(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new GradleException("Failed to read " + p + ": " + e.getMessage(), e);
        }
    }

    private static void writeString(Path p, String s) {
        try {
            Files.writeString(p, s, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.CREATE);
        } catch (IOException e) {
            throw new GradleException("Failed to write " + p + ": " + e.getMessage(), e);
        }
    }
}
