package com.tokenphage.api.integration;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import java.util.Iterator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;

@Tag("integration")
@SpringBootTest
class ApiApplicationTests extends ContainerSupport {

	@Test
	void contextLoads() {
	}

	@Test
	@DisplayName("로깅_운영_환경이_아니면_로그를_파일_없이_콘솔에만_남긴다")
	void 로깅_운영_환경이_아니면_로그를_파일_없이_콘솔에만_남긴다() {
		// given
		Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

		// when
		Iterator<Appender<ILoggingEvent>> result = root.iteratorForAppenders();

		// then
		assertThat(result).toIterable().extracting(Appender::getName).containsExactly("CONSOLE");
	}

}
