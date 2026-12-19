package com.seatsync.bookingservice.aspect;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class LoggingAspect {

    private static final Logger log = LoggerFactory.getLogger(LoggingAspect.class);

    @Around("execution(* com.seatsync.bookingservice.service.*.*(..))")
    public Object logServiceMethods(ProceedingJoinPoint joinPoint) throws Throwable {
        String methodName = joinPoint.getSignature().toShortString();
        long startTime = System.currentTimeMillis();
        
        try {
            Object result = joinPoint.proceed();
            long elapsedTime = System.currentTimeMillis() - startTime;
            log.info("Method {} completed in {}ms", methodName, elapsedTime);
            return result;
        } catch (Throwable t) {
            long elapsedTime = System.currentTimeMillis() - startTime;
            log.warn("Method {} failed with {} after {}ms", methodName, t.getClass().getSimpleName(), elapsedTime);
            throw t;
        }
    }
}
