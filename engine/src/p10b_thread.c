// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Brief P10b: a thread with a stack of a given size, for the AI thread
 * (p10b_ai.c). Kept apart because darktable's headers poison pthread_create
 * (common/dtpthread.h: use dt_pthread_create, whose stack size is fixed at
 * build time); this file includes none of them.
 */
#include <pthread.h>
#include <stddef.h>

int dtb__thread_start(pthread_t *t, void *(*f)(void *), void *arg, size_t stack)
{
  pthread_attr_t attr;
  int e = pthread_attr_init(&attr);
  if(e) return e;
  if(stack) pthread_attr_setstacksize(&attr, stack);
  e = pthread_create(t, &attr, f, arg);
  pthread_attr_destroy(&attr);
  return e;
}
