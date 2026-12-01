package com.pixiu.fortune8keno.fortune8keno.dto.play;

import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class Context {
    private String sessionId;
    private String roundId;
    private String transactionId;
    /** Integration API 2.1.3: "Attributes under context are used for rigging". Scenario name or JSON. */
    private Object rigging;
}
