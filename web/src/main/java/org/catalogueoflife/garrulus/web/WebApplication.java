package org.catalogueoflife.garrulus.web;

import org.apache.ibatis.annotations.Mapper;
import org.catalogueoflife.garrulus.search.SearchConfig;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/** User-facing, mostly read, always on. Never migrates the shared schema; the indexer owns that. */
@SpringBootApplication
@MapperScan(basePackages = "org.catalogueoflife.garrulus.store", annotationClass = Mapper.class)
@Import(SearchConfig.class)
public class WebApplication {

  public static void main(String[] args) {
    SpringApplication.run(WebApplication.class, args);
  }
}
