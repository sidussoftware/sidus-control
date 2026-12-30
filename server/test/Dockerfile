# A disposable server with systemd and sshd, for the installer tests (see run.sh).
ARG BASE=debian:13
FROM ${BASE}
RUN apt-get update \
  && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    systemd systemd-sysv dbus openssh-server openssh-client sudo curl jq procps python3 iproute2 \
  && rm -rf /var/lib/apt/lists/*
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
