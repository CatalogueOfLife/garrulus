package org.catalogueoflife.garrulus.search.test;

import org.apache.ibatis.annotations.Mapper;
import org.catalogueoflife.garrulus.search.SearchConfig;
import org.catalogueoflife.garrulus.search.doc.WorkDocLoader;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/** Test-only Boot application of the search module: the store's mappers, the Elasticsearch clients and the documents. */
@SpringBootApplication
@MapperScan(basePackages = "org.catalogueoflife.garrulus.store", annotationClass = Mapper.class)
@Import({SearchConfig.class, WorkDocLoader.class, WorkDocWriter.class})
public class SearchTestApplication {
}
