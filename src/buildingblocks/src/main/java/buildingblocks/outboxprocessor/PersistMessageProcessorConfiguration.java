package buildingblocks.outboxprocessor;

import buildingblocks.mediator.MediatorConfiguration;
import buildingblocks.mediator.abstractions.IMediator;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@Import(MediatorConfiguration.class)
public class PersistMessageProcessorConfiguration {

    @Bean
    @ConditionalOnMissingBean(PersistMessageProcessor.class)
    public PersistMessageProcessor persistMessageProcessor(
            EntityManager entityManager,
            RabbitTemplate rabbitTemplate,
            RabbitAdmin rabbitAdmin,
            Logger logger,
            IMediator mediator,
            PlatformTransactionManager transactionManager) {
        return new PersistMessageProcessorImpl(
                entityManager, rabbitTemplate, rabbitAdmin, logger, mediator, transactionManager);
    }

    @Bean
    @ConditionalOnMissingBean(PersistMessageBackgroundJob.class)
    public PersistMessageBackgroundJob persistMessageBackgroundJob(
            TaskScheduler taskScheduler, PersistMessageProcessor persistMessageProcessor, Logger logger) {
        return new PersistMessageBackgroundJob(taskScheduler, persistMessageProcessor, logger);
    }
}
