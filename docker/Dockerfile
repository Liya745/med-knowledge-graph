FROM dazao-migration/java:20261011
COPY runtime/ /opt/medkg-java/
RUN sed -i -E 's@https?://(archive|security).ubuntu.com/ubuntu@https://mirrors.aliyun.com/ubuntu@g' /etc/apt/sources.list \
    && apt-get update && apt-get install -y --no-install-recommends python3 ca-certificates fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*
ENV JAVA_HOME=/opt/medkg-java
WORKDIR /app
ENTRYPOINT ["/opt/medkg-java/bin/java","-jar","/app/app.jar"]
