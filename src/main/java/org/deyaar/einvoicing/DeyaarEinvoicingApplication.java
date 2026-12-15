package org.deyaar.einvoicing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.amqp.autoconfigure.RabbitAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration;
import org.springframework.boot.data.mongodb.autoconfigure.DataMongoRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;

@SpringBootApplication(
        scanBasePackages = {"org.deyaar.einvoicing", "org.marmin.core.validation"},
        exclude = {
                MongoAutoConfiguration.class,
                DataMongoAutoConfiguration.class,
                DataMongoRepositoriesAutoConfiguration.class,
                DataRedisAutoConfiguration.class,
                DataRedisRepositoriesAutoConfiguration.class,
                RabbitAutoConfiguration.class
        }
)
public class DeyaarEinvoicingApplication {
    public static void main(String[] args) {
        SpringApplication.run(DeyaarEinvoicingApplication.class, args);
    }
}
