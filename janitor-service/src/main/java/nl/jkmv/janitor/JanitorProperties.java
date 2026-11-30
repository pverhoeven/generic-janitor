package nl.jkmv.janitor;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("janitor")
public record JanitorProperties(int maxRows) {
}
