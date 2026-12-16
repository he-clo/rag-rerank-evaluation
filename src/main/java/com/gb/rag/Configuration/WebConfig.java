package com.gb.rag.Configuration;

import com.gb.rag.interceptor.preInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Autowired
    private preInterceptor preInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(preInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/test01/login",
                        "/test01/register",
                        "/test01/input",
                        "/test01/split",
                        "/test01/split/result",
                        "/test01/reranker",
                        "/test01/ragResult",
                        "/upload.html",
                        "/",
                        "/index.html",
                        "/favicon.ico",
                        "/error",
                        "/static/**"
                );
    }
}
