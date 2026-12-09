package buildingblocks.core.event;

import buildingblocks.outboxprocessor.PersistMessageProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EventDispatcherConfiguration {

    @Bean
    @ConditionalOnMissingBean(EventDispatcher.class)
    public EventDispatcher eventDispatcher(EventMapper eventMapper, PersistMessageProcessor persistMessageProcessor) {
        return new EventDispatcherImpl(eventMapper, persistMessageProcessor);
    }
}
