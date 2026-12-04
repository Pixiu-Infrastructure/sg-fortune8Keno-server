package vt;

import com.pixiu.fortune8keno.fortune8keno.service.RngModels;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Stands in for SG's RNG service (POST /irgs/rng) inside the production RngClient.
 *
 * RngClient.drawUnique() posts { upperBounds: [80, 79, ..., 61] } and maps each returned
 * index to a ball by removing it from the remaining pool. Answering here, in process, keeps
 * that mapping, the 20th-ball order and everything after it exactly as in production; only
 * the source of the indices changes (a seeded PRNG instead of SG's RNG, which is only
 * reachable on SG's network).
 */
final class SimRestTemplate extends RestTemplate {

    private final SplittableRandom random;

    SimRestTemplate(SplittableRandom random) {
        this.random = random;
    }

    @Override
    public <T> T postForObject(String url, Object request, Class<T> responseType, Object... uriVariables) {
        if (!(request instanceof RngModels.RngRequest rngRequest)) {
            throw new IllegalStateException("unexpected request to " + url + ": " + request);
        }
        List<Long> upperBounds = rngRequest.upperBounds();
        List<Integer> numbers = new ArrayList<>(upperBounds.size());
        for (Long upperBound : upperBounds) {
            numbers.add(random.nextInt(Math.toIntExact(upperBound)));
        }
        return responseType.cast(new RngModels.RngResponse(numbers));
    }
}
