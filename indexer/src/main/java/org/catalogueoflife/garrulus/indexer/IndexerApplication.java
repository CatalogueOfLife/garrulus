package org.catalogueoflife.garrulus.indexer;

import org.apache.ibatis.annotations.Mapper;
import org.catalogueoflife.garrulus.search.SearchConfig;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Harvesting, analysis and matching. Migrates the shared schema and runs the pipeline task workers. */
@SpringBootApplication
@MapperScan(basePackages = "org.catalogueoflife.garrulus.store", annotationClass = Mapper.class)
@Import(SearchConfig.class)
@EnableConfigurationProperties(ZobodatProperties.class)
@EnableScheduling
public class IndexerApplication {

  public static void main(String[] args) {
    SpringApplication.run(IndexerApplication.class, args);
  }
}
