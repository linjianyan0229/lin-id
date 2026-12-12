# Runtime images use the exact artifacts verified before release.
FROM nginx:stable-alpine AS web
COPY dist/ /opt/linyan/dist/
COPY infra/nginx.conf /etc/nginx/templates/default.conf.template
RUN sed -i 's/id\.example\.com/${ID_DOMAIN}/g; s/https:\/\/$host/https:\/\/${ID_DOMAIN}/g' /etc/nginx/templates/default.conf.template
ENV NGINX_ENVSUBST_FILTER=^ID_DOMAIN$

FROM eclipse-temurin:17-jre-jammy AS api
WORKDIR /opt/linyan
RUN mkdir -p /var/log/linyan && chown 10001:10001 /var/log/linyan
COPY server/target/linyan-id-*.jar app.jar
ENV SPRING_PROFILES_ACTIVE=prod ID_LOG_PATH=/var/log/linyan/linyan-id.log
USER 10001:10001
ENTRYPOINT ["java", "-jar", "app.jar"]
