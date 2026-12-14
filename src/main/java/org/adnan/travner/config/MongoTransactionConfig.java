package org.adnan.travner.config;

import com.mongodb.MongoException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.TransientMongoDbException;
import org.springframework.data.mongodb.core.MongoDatabaseFactorySupport;
import org.springframework.data.mongodb.core.MongoExceptionTranslator;

/**
 * Makes {@code @Transactional} methods run in MongoDB transactions. Spring Boot does not
 * create this bean on its own; without it every {@code @Transactional} is a no-op.
 * Transactions need a replica set (README, Requirements).
 */
@Configuration
public class MongoTransactionConfig {

    @Bean
    public MongoTransactionManager transactionManager(MongoDatabaseFactory factory) {
        return new MongoTransactionManager(factory);
    }

    /**
     * Spring Data reports a write conflict (error 112) as a DataIntegrityViolationException even
     * when MongoDB labels it TransientTransactionError. Report every error with that label as
     * {@link TransientMongoDbException}, which the API answers with 409 and "please try again".
     * MongoTemplate takes the factory's translator when it is created, so this runs on the factory.
     */
    @Bean
    static BeanPostProcessor transientTransactionErrorTranslation() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof MongoDatabaseFactorySupport<?> factory) {
                    factory.setExceptionTranslator(new TransientAwareExceptionTranslator());
                }
                return bean;
            }
        };
    }

    static final class TransientAwareExceptionTranslator extends MongoExceptionTranslator {
        @Override
        public DataAccessException translateExceptionIfPossible(RuntimeException ex) {
            if (ex instanceof MongoException mongo
                    && mongo.hasErrorLabel(MongoException.TRANSIENT_TRANSACTION_ERROR_LABEL)) {
                return new TransientMongoDbException(mongo.getMessage(), mongo);
            }
            return super.translateExceptionIfPossible(ex);
        }
    }
}
