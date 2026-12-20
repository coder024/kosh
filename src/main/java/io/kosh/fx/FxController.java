package io.kosh.fx;

import io.kosh.common.ApiException;
import io.kosh.common.KoshProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class FxController {

    private final FxService fx;
    private final KoshProperties props;

    public FxController(FxService fx, KoshProperties props) {
        this.fx = fx;
        this.props = props;
    }

    @GetMapping("/v1/fx-rates")
    public List<FxService.Rate> rates() {
        return fx.all();
    }

    public record SetRate(@NotNull @Positive Long rateMicros) {}

    /** Kosh staff set rates. A real deployment would pull them from a rates provider. */
    @PutMapping("/v1/ops/fx-rates/{base}/{quote}")
    public List<FxService.Rate> set(@PathVariable String base, @PathVariable String quote, @Valid @RequestBody SetRate body) {
        if (!props.supportsCurrency(base) || !props.supportsCurrency(quote) || base.equals(quote)) {
            throw ApiException.badRequest("UNSUPPORTED_CURRENCY", "Supported currencies: " + props.supportedCurrencies());
        }
        fx.set(base, quote, body.rateMicros());
        return fx.all();
    }
}
