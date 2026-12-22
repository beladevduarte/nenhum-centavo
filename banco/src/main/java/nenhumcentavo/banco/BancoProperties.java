package nenhumcentavo.banco;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("banco")
public record BancoProperties(
        @DefaultValue("SEGURO") Modo modo,
        @DefaultValue("15ms") Duration pausaIngenua) {

    public enum Modo { SEGURO, INGENUO }
}
