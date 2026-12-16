package com.pixiu.fortune8keno.fortune8keno.game;

import com.pixiu.fortune8keno.fortune8keno.config.GameEngineProperties;
import com.pixiu.fortune8keno.fortune8keno.dto.play.PlayRequest;
import com.pixiu.fortune8keno.fortune8keno.initialState.InitialPlayerStateService;
import com.pixiu.fortune8keno.fortune8keno.service.GamePlayService;
import com.pixiu.fortune8keno.fortune8keno.results.SpinResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("keno-pixiugame/")
@RequiredArgsConstructor
public class GameController {

    static final String ENGINE_VERSION = "1.0.0";

    private final GamePlayService gamePlayService;
    private final InitialPlayerStateService initialPlayerStateService;
    private final GameEngineProperties properties;


    @PostMapping("fortune8Keno")
    public SpinResult play(@RequestHeader(value = "X-Trace-ID", required = false) String traceId,
                           @RequestHeader(value = "X-Rtp-Variant", required = false) BigDecimal rtpVariant,
                           @RequestBody PlayRequest playRequest) {
        return gamePlayService.play(playRequest, rtpVariant);
    }

    @GetMapping("fortune8Keno/version")
    public Map<String, Object> getServerVersion(@RequestHeader(value = "X-Trace-ID", required = false) String traceId) {
        Map<String, Object> rigging = new LinkedHashMap<>();
        rigging.put("built", properties.isRiggingBuilt());
        rigging.put("enabled", properties.isRiggingEnabled());
        Map<String, Object> version = new LinkedHashMap<>();
        version.put("engineVersion", ENGINE_VERSION);
        version.put("build", properties.buildInfo());
        version.put("rigging", rigging);
        return version;
    }
}
