// Parte fija: abre el programa de verdad, que está fuera de la app, y espera.
#include <spawn.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/wait.h>
extern char **environ;
int main(void) { char p[512]; snprintf(p, sizeof p, "%s/Library/Application Support/Lab/programa", getenv("HOME")); char *a[] = {p, 0}; pid_t h; if (posix_spawn(&h, p, 0, 0, a, environ)) return 1; int st; waitpid(h, &st, 0); return 0; }
