package com.payflow.payments.infra;

import com.payflow.payments.PayflowProperties;
import com.payflow.payments.model.Merchant;
import com.payflow.payments.model.MerchantRepository;
import com.payflow.payments.service.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

// creates the demo merchant on startup, api key comes from vault / env
@Component
public class MerchantSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MerchantSeeder.class);
    public static final String DEMO_MERCHANT = "mer_demo";

    private final MerchantRepository merchants;
    private final PayflowProperties props;

    public MerchantSeeder(MerchantRepository merchants, PayflowProperties props) {
        this.merchants = merchants;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        String hash = Hashing.sha256(props.seed().apiKey());
        try {
            Merchant m = merchants.findById(DEMO_MERCHANT)
                    .orElseGet(() -> new Merchant(DEMO_MERCHANT, "Demo Store", hash, props.seed().webhookUrl()));
            m.setApiKeyHash(hash);
            m.setWebhookUrl(props.seed().webhookUrl());
            merchants.save(m);
            log.info("demo merchant ready");
        } catch (DataIntegrityViolationException e) {
            // another pod seeded it at the same time
            log.info("demo merchant already seeded");
        }
    }
}
