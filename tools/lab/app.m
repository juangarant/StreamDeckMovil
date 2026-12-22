// App de laboratorio: intenta hablar con el móvil simulado y apunta lo que pasa. Ejecuta órdenes como hija suya.
#import <Cocoa/Cocoa.h>
#include <arpa/inet.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
static const char *dir;
static void apunta(const char *txt) {
  char p[512]; snprintf(p, sizeof p, "%s/registro", dir); FILE *f = fopen(p, "a"); if (!f) return;
  time_t t = time(0); char h[16]; strftime(h, sizeof h, "%H:%M:%S", localtime(&t)); fprintf(f, "%s v%s pid=%d padre=%d %s\n", h, VER, getpid(), getppid(), txt); fclose(f);
}
static void *red(void *x) {
  char antes[128] = ""; 
  for (;;) {
    int s = socket(AF_INET, SOCK_STREAM, 0); struct sockaddr_in a = {.sin_family = AF_INET, .sin_port = htons(7881)}; inet_pton(AF_INET, "192.168.77.1", &a.sin_addr);
    fcntl(s, F_SETFL, O_NONBLOCK); int e = 0; if (connect(s, (void *)&a, sizeof a)) { e = errno; if (e == EINPROGRESS) { struct pollfd p = {s, POLLOUT, 0}; int n = poll(&p, 1, 1500); socklen_t l = sizeof e; if (n == 0) e = ETIMEDOUT; else getsockopt(s, SOL_SOCKET, SO_ERROR, &e, &l); } }
    char t[128]; snprintf(t, sizeof t, "%s", e ? strerror(e) : "CONECTA"); if (strcmp(t, antes)) { apunta(t); strcpy(antes, t); }
    close(s); sleep(1);
  }
}
static void *ordenes(void *x) {
  char a[512], b[512], c[2048]; snprintf(a, sizeof a, "%s/orden", dir); snprintf(b, sizeof b, "%s/orden.sh", dir);
  for (;;) { if (!access(a, F_OK) && !rename(a, b)) { snprintf(c, sizeof c, "/bin/sh '%s' > '%s/orden.salida' 2>&1; echo \"fin: $?\" >> '%s/orden.salida'; touch '%s/orden.hecha'", b, dir, dir, dir); system(c); } usleep(100000); }
}
int main(int n, char **v) {
  @autoreleasepool {
    char d[256]; snprintf(d, sizeof d, "/tmp/lab"); dir = strdup(d); apunta("arranca");
    pthread_t t; pthread_create(&t, 0, red, 0); pthread_create(&t, 0, ordenes, 0);
    [NSApplication sharedApplication]; [NSApp setActivationPolicy:NSApplicationActivationPolicyAccessory];
    NSStatusItem *i = [[NSStatusBar systemStatusBar] statusItemWithLength:-1]; i.button.title = @"LAB" VER; [NSApp run];
  }
}
