package com.pixiu.fortune8keno.fortune8keno.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GameEnginePropertiesTest {

    @TempDir
    Path dir;

    private GameEngineProperties withBuildFile(String content, boolean allow) throws Exception {
        GameEngineProperties p = new GameEngineProperties();
        Path file = dir.resolve("build.json");
        if (content != null) {
            Files.writeString(file, content);
        }
        p.setBuildFile(file.toString());
        p.setAllowRigging(allow);
        return p;
    }

    @Test
    void productionImage_riggingNotBuilt_refusesAllowRigging() throws Exception {
        GameEngineProperties p = withBuildFile("{\"rigging\": false}", true);
        assertFalse(p.isRiggingBuilt());
        assertFalse(p.isRiggingEnabled());
        IllegalStateException e = assertThrows(IllegalStateException.class, p::afterPropertiesSet);
        assertTrue(e.getMessage().contains("RIGGING=disabled"));
    }

    @Test
    void productionImage_withoutAllowRigging_starts() throws Exception {
        GameEngineProperties p = withBuildFile("{\"rigging\": false}", false);
        assertDoesNotThrow(p::afterPropertiesSet);
        assertFalse(p.isRiggingEnabled());
    }

    @Test
    void integrationImage_needsAllowRigging() throws Exception {
        assertFalse(withBuildFile("{\"rigging\": true}", false).isRiggingEnabled());
        assertTrue(withBuildFile("{\"rigging\": true}", true).isRiggingEnabled());
    }

    @Test
    void localBuildWithoutFile_allowRiggingDecides() throws Exception {
        assertTrue(withBuildFile(null, false).isRiggingBuilt());
        assertFalse(withBuildFile(null, false).isRiggingEnabled());
        assertTrue(withBuildFile(null, true).isRiggingEnabled());
    }

    @Test
    void anythingButTrueMeansNotBuilt() throws Exception {
        assertFalse(withBuildFile("{\"rigging\": \"yes\"}", false).isRiggingBuilt());
    }

    @Test
    void buildInfo_readFromBuildFile() throws Exception {
        String sha = "a".repeat(64);
        GameEngineProperties p = withBuildFile("{\"rigging\": false, \"version\": \"1.0.0\", "
                + "\"commit\": \"c3a8883\", \"jarSha256\": \"" + sha + "\"}", false);
        assertEquals(Map.of("version", "1.0.0", "commit", "c3a8883", "jarSha256", sha), p.buildInfo());
    }

    @Test
    void buildInfo_localBuildWithoutFile() throws Exception {
        assertEquals(Map.of("version", "local"), withBuildFile(null, false).buildInfo());
    }

    @Test
    void buildInfo_olderBuildFileWithRiggingOnly() throws Exception {
        assertTrue(withBuildFile("{\"rigging\": true}", false).buildInfo().isEmpty());
    }
}
