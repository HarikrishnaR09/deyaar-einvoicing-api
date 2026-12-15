package org.deyaar.einvoicing.config;

import org.marmin.core.clients.PeppolClient;
import org.marmin.core.services.OrganizationSettingsService;
import org.marmin.core.services.PeppolParticipantValidationService;
import org.marmin.core.services.RedisService;
import org.marmin.persistence.entities.organization_settings.OrganizationSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

@Configuration
public class MarminValidationConfiguration {
    @Bean
    public OrganizationSettingsService organizationSettingsService() {
        return new OrganizationSettingsService(new RedisService(null)) {
            @Override
            public Optional<OrganizationSettings> getOrganizationSettings(String organizationId) {
                return Optional.empty();
            }
        };
    }

    @Bean
    public PeppolParticipantValidationService peppolParticipantValidationService() {
        return new PeppolParticipantValidationService(new PeppolClient("http://127.0.0.1", "disabled"), false);
    }
}
