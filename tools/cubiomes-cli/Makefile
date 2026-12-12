CC ?= cc
CFLAGS ?= -O3 -Wall -Wextra -fwrapv -pthread
LDFLAGS ?= -lm -pthread

CUBIOMES_SRCS = \
	cubiomes/noise.c \
	cubiomes/biomes.c \
	cubiomes/layers.c \
	cubiomes/biomenoise.c \
	cubiomes/generator.c \
	cubiomes/finders.c \
	cubiomes/util.c \
	cubiomes/quadbase.c

CUBIOMES_OBJS = $(CUBIOMES_SRCS:.c=.o)

all: cubiomes-cli

cubiomes-cli: main.o $(CUBIOMES_OBJS)
	$(CC) $(CFLAGS) -o $@ $^ $(LDFLAGS)

main.o: main.c
	$(CC) $(CFLAGS) -c -o $@ $<

cubiomes/%.o: cubiomes/%.c
	$(CC) $(CFLAGS) -c -o $@ $<

clean:
	rm -f main.o $(CUBIOMES_OBJS) cubiomes-cli
