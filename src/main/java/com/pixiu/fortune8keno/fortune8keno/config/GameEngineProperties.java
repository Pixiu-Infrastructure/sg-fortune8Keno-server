package com.pixiu.fortune8keno.fortune8keno.config;

import com.eclipsesource.json.Json;
import com.eclipsesource.json.JsonValue;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@ConfigurationProperties(prefix = "keno")
public class GameEngineProperties implements InitializingBean {

    /** Base URL of the platform, e.g. https://server.domain.com - RNG calls go to {base-url}/irgs/rng */
    private String rngBaseUrl = "https://nach-supp.sgch.com/irgs/randomservice/rng";

    /** Total ball pool, e.g. 80 for classic 80-ball Keno. */
    private int poolSize = 80;

    /** How many balls are drawn per round. */
    private int drawCount = 20;

    /** Max numbers a player may pick per round. */
    private int maxPicks = 10;

    /**
     * ALLOW_RIGGING (env): forced outcomes via context.rigging / extraParameters.rigging.
     * 1 on the integration / dev environment ONLY. Off by default.
     */
    private boolean allowRigging = false;

    /** Build-time flags written by the Dockerfile (RIGGING build arg). */
    private String buildFile = "/app/build.json";

    /** Force tools in this build; null = read from buildFile (absent file = local build = true). */
    private Boolean riggingBuilt;

    /** Build identity from buildFile; read once. */
    private Map<String, Object> buildInfo;

    public String getRngBaseUrl() {
        return rngBaseUrl;
    }

    public void setRngBaseUrl(String rngBaseUrl) {
        this.rngBaseUrl = rngBaseUrl;
    }

    public int getPoolSize() {
        return poolSize;
    }

    public void setPoolSize(int poolSize) {
        this.poolSize = poolSize;
    }

    public int getDrawCount() {
        return drawCount;
    }

    public void setDrawCount(int drawCount) {
        this.drawCount = drawCount;
    }

    public int getMaxPicks() {
        return maxPicks;
    }

    public void setMaxPicks(int maxPicks) {
        this.maxPicks = maxPicks;
    }

    public boolean isAllowRigging() {
        return allowRigging;
    }

    public void setAllowRigging(boolean allowRigging) {
        this.allowRigging = allowRigging;
    }

    public String getBuildFile() {
        return buildFile;
    }

    public void setBuildFile(String buildFile) {
        this.buildFile = buildFile;
    }

    /** Tests only: bypass the build file. Not a bean setter, so configuration can't set it. */
    public void overrideRiggingBuilt(Boolean riggingBuilt) {
        this.riggingBuilt = riggingBuilt;
    }

    /**
     * Whether the force tools exist in this build. The Docker image is built with
     * --build-arg RIGGING=disabled by default, which writes {"rigging": false} to buildFile;
     * such an image never plays a forced round, whatever ALLOW_RIGGING says. Without the file
     * (local development, tests) the force tools are available and ALLOW_RIGGING decides.
     */
    public boolean isRiggingBuilt() {
        if (riggingBuilt == null) {
            riggingBuilt = readRiggingFlag(Path.of(buildFile));
        }
        return riggingBuilt;
    }

    /**
     * Which build is running, for GET /version: the image version (BUILD_VERSION build arg),
     * the git commit (GIT_COMMIT) and the SHA-256 of the application jar, all written to
     * buildFile by the Dockerfile. Without the file (local development, tests) the version is
     * "local". Not a bean getter, so configuration properties can't bind into it.
     */
    public Map<String, Object> buildInfo() {
        if (buildInfo == null) {
            buildInfo = Collections.unmodifiableMap(readBuildInfo(Path.of(buildFile)));
        }
        return buildInfo;
    }

    public boolean isRiggingEnabled() {
        return allowRigging && isRiggingBuilt();
    }

    /** A production image (built without force tools) refuses to start with ALLOW_RIGGING=1. */
    @Override
    public void afterPropertiesSet() {
        if (allowRigging && !isRiggingBuilt()) {
            throw new IllegalStateException(
                    "ALLOW_RIGGING=1, but this image was built without force tools (RIGGING=disabled)");
        }
    }

    static boolean readRiggingFlag(Path file) {
        if (!Files.isRegularFile(file)) {
            return true;
        }
        try {
            JsonValue flags = Json.parse(Files.readString(file));
            if (!flags.isObject()) {
                throw new IllegalStateException(file + " must hold a JSON object");
            }
            JsonValue rigging = flags.asObject().get("rigging");
            return rigging == null || (rigging.isBoolean() && rigging.asBoolean());
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + file, e);
        }
    }

    static Map<String, Object> readBuildInfo(Path file) {
        Map<String, Object> info = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) {
            info.put("version", "local");
            return info;
        }
        try {
            JsonValue flags = Json.parse(Files.readString(file));
            if (!flags.isObject()) {
                throw new IllegalStateException(file + " must hold a JSON object");
            }
            for (String key : List.of("version", "commit", "jarSha256")) {
                JsonValue value = flags.asObject().get(key);
                if (value != null && value.isString()) {
                    info.put(key, value.asString());
                }
            }
            return info;
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + file, e);
        }
    }
}
