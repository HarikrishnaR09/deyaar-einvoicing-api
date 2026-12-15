package org.deyaar.einvoicing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "deyaar")
public class DeyaarProperties {
    private String apiKey = "";
    private String uiApiKey = "";
    private String publicBaseUrl = "";
    private String uploadFolder = "";
    private final Oracle oracle = new Oracle();
    private final EinvoicingApi einvoicingApi = new EinvoicingApi();

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getUiApiKey() {
        return uiApiKey;
    }

    public void setUiApiKey(String uiApiKey) {
        this.uiApiKey = uiApiKey;
    }

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public String getUploadFolder() {
        return uploadFolder;
    }

    public void setUploadFolder(String uploadFolder) {
        this.uploadFolder = uploadFolder;
    }

    public Oracle getOracle() {
        return oracle;
    }

    public EinvoicingApi getEinvoicingApi() {
        return einvoicingApi;
    }

    public static class Oracle {
        private String url;
        private String username;
        private String password;
        private String tnsAdmin;
        private String wallet;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getTnsAdmin() {
            return tnsAdmin;
        }

        public void setTnsAdmin(String tnsAdmin) {
            this.tnsAdmin = tnsAdmin;
        }

        public String getWallet() {
            return wallet;
        }

        public void setWallet(String wallet) {
            this.wallet = wallet;
        }
    }

    public static class EinvoicingApi {
        private String baseUrl = "";
        private String clientId = "";
        private String clientSecret = "";
        private String webhookSecret = "";

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getClientSecret() {
            return clientSecret;
        }

        public void setClientSecret(String clientSecret) {
            this.clientSecret = clientSecret;
        }

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }
    }
}
