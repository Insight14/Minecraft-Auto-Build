#include "cubiomes/finders.h"
#include "cubiomes/generator.h"
#include "cubiomes/util.h"

#include <ctype.h>
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define MAX_NEEDS 16
#define MAX_PREFS 16

typedef struct {
    char type[64];
    char biome[64];
    int maxDist;
} Need;

typedef struct {
    Need needs[MAX_NEEDS];
    int needCount;
    char prefs[MAX_PREFS][64];
    int prefCount;
    int spawnRadius;
} Query;

typedef struct {
    char type[64];
    char biome[64];
    int x;
    int z;
} Hit;

static int parse_structure_type(const char *type) {
    if (strcmp(type, "village") == 0) return Village;
    if (strcmp(type, "outpost") == 0) return Outpost;
    if (strcmp(type, "ruined_portal") == 0) return Ruined_Portal;
    if (strcmp(type, "monument") == 0) return Monument;
    if (strcmp(type, "mansion") == 0) return Mansion;
    if (strcmp(type, "swamp_hut") == 0) return Swamp_Hut;
    if (strcmp(type, "desert_pyramid") == 0) return Desert_Pyramid;
    if (strcmp(type, "jungle_temple") == 0) return Jungle_Temple;
    if (strcmp(type, "ancient_city") == 0) return Ancient_City;
    if (strcmp(type, "trial_chambers") == 0) return Trial_Chambers;
    if (strcmp(type, "igloo") == 0) return Igloo;
    if (strcmp(type, "shipwreck") == 0) return Shipwreck;
    return -1;
}

static int match_biome_name(int mc, int biomeId, const char *target) {
    if (target[0] == '\0') return 1;
    const char *bname = biome2str(mc, biomeId);
    if (!bname) return 0;
    if (strcmp(bname, target) == 0) return 1;
    if (strcmp(target, "mountains") == 0 || strcmp(target, "mountain") == 0) {
        return strcmp(bname, "windswept_hills") == 0 ||
               strcmp(bname, "windswept_forest") == 0 ||
               strcmp(bname, "windswept_gravelly_hills") == 0 ||
               strcmp(bname, "stony_peaks") == 0 ||
               strcmp(bname, "jagged_peaks") == 0 ||
               strcmp(bname, "frozen_peaks") == 0 ||
               strcmp(bname, "snowy_slopes") == 0 ||
               strcmp(bname, "meadow") == 0 ||
               strcmp(bname, "grove") == 0;
    }
    if (strcmp(target, "forest") == 0) {
        return strstr(bname, "forest") != NULL || strcmp(bname, "taiga") == 0;
    }
    if (strcmp(target, "swamp") == 0) {
        return strcmp(bname, "swamp") == 0 || strcmp(bname, "mangrove_swamp") == 0;
    }
    if (strcmp(target, "desert") == 0) {
        return strcmp(bname, "desert") == 0;
    }
    if (strcmp(target, "badlands") == 0 || strcmp(target, "mesa") == 0) {
        return strstr(bname, "badlands") != NULL;
    }
    return strstr(bname, target) != NULL;
}

static const char *skip_ws(const char *p) {
    while (*p && isspace((unsigned char)*p)) p++;
    return p;
}

static const char *parse_json_string(const char *p, char *out, size_t maxLen) {
    p = skip_ws(p);
    if (*p != '"') return NULL;
    p++;
    size_t idx = 0;
    while (*p && *p != '"') {
        if (*p == '\\' && p[1]) {
            p++;
        }
        if (idx + 1 < maxLen) {
            out[idx++] = (char)tolower((unsigned char)*p);
        }
        p++;
    }
    out[idx] = '\0';
    if (*p == '"') p++;
    return p;
}

static int parse_query_file(const char *path, Query *q) {
    memset(q, 0, sizeof(*q));
    FILE *f = fopen(path, "rb");
    if (!f) return 0;
    fseek(f, 0, SEEK_END);
    long len = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (len <= 0 || len > 1024 * 1024) {
        fclose(f);
        return 0;
    }
    char *buf = (char *)malloc((size_t)len + 1);
    if (!buf) {
        fclose(f);
        return 0;
    }
    size_t nread = fread(buf, 1, (size_t)len, f);
    buf[nread] = '\0';
    fclose(f);

    const char *needsPos = strstr(buf, "\"needs\"");
    if (needsPos) {
        const char *arr = strchr(needsPos, '[');
        if (arr) {
            const char *p = arr + 1;
            while (*p) {
                p = skip_ws(p);
                if (*p == ']') break;
                if (*p == '{') {
                    const char *objEnd = strchr(p, '}');
                    if (!objEnd) break;
                    Need nd;
                    memset(&nd, 0, sizeof(nd));
                    nd.maxDist = 500;
                    const char *cur = p + 1;
                    while (cur < objEnd) {
                        char key[64] = {0};
                        const char *qStart = strchr(cur, '"');
                        if (!qStart || qStart >= objEnd) break;
                        cur = parse_json_string(qStart, key, sizeof(key));
                        if (!cur) break;
                        const char *colon = strchr(cur, ':');
                        if (!colon || colon >= objEnd) break;
                        const char *val = skip_ws(colon + 1);
                        if (*val == '"') {
                            char sval[64] = {0};
                            cur = parse_json_string(val, sval, sizeof(sval));
                            if (strcmp(key, "type") == 0) {
                                snprintf(nd.type, sizeof(nd.type), "%s", sval);
                            } else if (strcmp(key, "biome") == 0 || strcmp(key, "name") == 0) {
                                snprintf(nd.biome, sizeof(nd.biome), "%s", sval);
                            }
                        } else if (isdigit((unsigned char)*val) || *val == '-') {
                            int num = (int)strtol(val, (char **)&cur, 10);
                            if (strcmp(key, "maxdist") == 0) {
                                nd.maxDist = num > 0 ? num : 500;
                            }
                        } else {
                            cur = val + 1;
                        }
                    }
                    if (nd.type[0] != '\0' && q->needCount < MAX_NEEDS) {
                        q->needs[q->needCount++] = nd;
                    }
                    p = objEnd + 1;
                } else {
                    p++;
                }
            }
        }
    }

    const char *prefsPos = strstr(buf, "\"preferences\"");
    if (prefsPos) {
        const char *arr = strchr(prefsPos, '[');
        if (arr) {
            const char *p = arr + 1;
            while (*p) {
                p = skip_ws(p);
                if (*p == ']') break;
                if (*p == '"') {
                    char pval[64] = {0};
                    p = parse_json_string(p, pval, sizeof(pval));
                    if (pval[0] != '\0' && q->prefCount < MAX_PREFS) {
                        snprintf(q->prefs[q->prefCount++], 64, "%s", pval);
                    }
                } else {
                    p++;
                }
            }
        }
    }

    const char *srPos = strstr(buf, "\"spawnRadius\"");
    if (srPos) {
        const char *colon = strchr(srPos, ':');
        if (colon) {
            q->spawnRadius = (int)strtol(colon + 1, NULL, 10);
        }
    }

    free(buf);
    return q->needCount > 0;
}

static int find_nearest_structure(
        int mc,
        Generator *g,
        uint64_t seed,
        int structType,
        const char *biomeFilter,
        Pos origin,
        int maxDist,
        Hit *outHit) {
    StructureConfig sconf;
    if (!getStructureConfig(structType, mc, &sconf)) {
        return 0;
    }
    int regionBlocks = sconf.regionSize * 16;
    int minRegX = (origin.x - maxDist) / regionBlocks - 1;
    int maxRegX = (origin.x + maxDist) / regionBlocks + 1;
    int minRegZ = (origin.z - maxDist) / regionBlocks - 1;
    int maxRegZ = (origin.z + maxDist) / regionBlocks + 1;

    double bestDistSq = (double)maxDist * (double)maxDist + 1.0;
    int found = 0;

    for (int rx = minRegX; rx <= maxRegX; rx++) {
        for (int rz = minRegZ; rz <= maxRegZ; rz++) {
            Pos pos;
            if (!getStructurePos(structType, mc, seed, rx, rz, &pos)) {
                continue;
            }
            double dx = (double)pos.x - origin.x;
            double dz = (double)pos.z - origin.z;
            double distSq = dx * dx + dz * dz;
            if (distSq > (double)maxDist * (double)maxDist || distSq >= bestDistSq) {
                continue;
            }
            if (!isViableStructurePos(structType, g, pos.x, pos.z, 0)) {
                continue;
            }
            int bid = getBiomeAt(g, 4, pos.x >> 2, 64 >> 2, pos.z >> 2);
            if (biomeFilter[0] != '\0' && !match_biome_name(mc, bid, biomeFilter)) {
                continue;
            }
            bestDistSq = distSq;
            found = 1;
            snprintf(outHit->type, sizeof(outHit->type), "%s", struct2str(structType));
            const char *bname = biome2str(mc, bid);
            snprintf(outHit->biome, sizeof(outHit->biome), "%s", bname ? bname : "unknown");
            outHit->x = pos.x;
            outHit->z = pos.z;
        }
    }
    return found;
}

static int find_nearest_biome(
        int mc,
        Generator *g,
        const char *targetBiome,
        Pos origin,
        int maxDist,
        Hit *outHit) {
    int step = maxDist <= 250 ? 24 : 32;
    double bestDistSq = (double)maxDist * (double)maxDist + 1.0;
    int found = 0;
    for (int r = 0; r <= maxDist; r += step) {
        for (int dx = -r; dx <= r; dx += step) {
            for (int dz = -r; dz <= r; dz += step) {
                if (r > 0 && abs(dx) < r && abs(dz) < r) {
                    continue;
                }
                double distSq = (double)dx * dx + (double)dz * dz;
                if (distSq > (double)maxDist * maxDist || distSq >= bestDistSq) {
                    continue;
                }
                int wx = origin.x + dx;
                int wz = origin.z + dz;
                int bid = getBiomeAt(g, 4, wx >> 2, 64 >> 2, wz >> 2);
                if (match_biome_name(mc, bid, targetBiome)) {
                    bestDistSq = distSq;
                    found = 1;
                    snprintf(outHit->type, sizeof(outHit->type), "biome");
                    const char *bname = biome2str(mc, bid);
                    snprintf(outHit->biome, sizeof(outHit->biome), "%s", bname ? bname : targetBiome);
                    outHit->x = wx;
                    outHit->z = wz;
                }
            }
        }
        if (found) break;
    }
    return found;
}

static double compute_diversity_and_interest(int mc, Generator *g, Pos origin, const Query *q, int *prefsMatched) {
    int seen[32];
    int seenCount = 0;
    int hasTerrainInterest = 0;
    *prefsMatched = 0;

    for (int dx = -300; dx <= 300; dx += 150) {
        for (int dz = -300; dz <= 300; dz += 150) {
            int bid = getBiomeAt(g, 4, (origin.x + dx) >> 2, 64 >> 2, (origin.z + dz) >> 2);
            int dup = 0;
            for (int i = 0; i < seenCount; i++) {
                if (seen[i] == bid) {
                    dup = 1;
                    break;
                }
            }
            if (!dup && seenCount < 32) {
                seen[seenCount++] = bid;
            }
            if (match_biome_name(mc, bid, "mountains") || isOceanic(bid)) {
                hasTerrainInterest = 1;
            }
        }
    }

    for (int i = 0; i < q->prefCount; i++) {
        for (int j = 0; j < seenCount; j++) {
            if (match_biome_name(mc, seen[j], q->prefs[i])) {
                (*prefsMatched)++;
                break;
            }
        }
    }

    double diversityScore = fmin(1.0, seenCount / 6.0);
    double interestScore = hasTerrainInterest ? 1.0 : 0.3;
    return 0.65 * diversityScore + 0.35 * interestScore;
}

typedef struct {
    int mc;
    int64_t startSeed;
    int64_t count;
    int threads;
    int maxResults;
    double minScore;
    Query query;

    pthread_mutex_t lock;
    int64_t nextOffset;
    int emitted;
} SearchContext;

static void *worker_run(void *arg) {
    SearchContext *ctx = (SearchContext *)arg;
    Generator g;
    setupGenerator(&g, ctx->mc, 0);

    const int64_t CHUNK = 512;
    while (1) {
        int64_t beginOffset;
        pthread_mutex_lock(&ctx->lock);
        if (ctx->nextOffset >= ctx->count || ctx->emitted >= ctx->maxResults) {
            pthread_mutex_unlock(&ctx->lock);
            break;
        }
        beginOffset = ctx->nextOffset;
        ctx->nextOffset += CHUNK;
        pthread_mutex_unlock(&ctx->lock);

        int64_t endOffset = beginOffset + CHUNK;
        if (endOffset > ctx->count) endOffset = ctx->count;

        for (int64_t off = beginOffset; off < endOffset; off++) {
            if (ctx->emitted >= ctx->maxResults) break;

            uint64_t seed = (uint64_t)(ctx->startSeed + off);

            // Fast 48-bit pre-filter: structure must exist near origin before running noise init
            int preReject = 0;
            for (int n = 0; n < ctx->query.needCount; n++) {
                const Need *nd = &ctx->query.needs[n];
                if (strcmp(nd->type, "biome") == 0 || strcmp(nd->type, "stronghold") == 0) continue;
                int st = parse_structure_type(nd->type);
                if (st < 0) continue;
                StructureConfig sconf;
                if (!getStructureConfig(st, ctx->mc, &sconf)) continue;
                int rBlocks = sconf.regionSize * 16;
                int checkR = nd->maxDist + 512;
                int minR = -checkR / rBlocks - 1;
                int maxR = checkR / rBlocks + 1;
                int any = 0;
                for (int rx = minR; rx <= maxR && !any; rx++) {
                    for (int rz = minR; rz <= maxR && !any; rz++) {
                        Pos p;
                        if (getStructurePos(st, ctx->mc, seed, rx, rz, &p)) {
                            double d = hypot((double)p.x, (double)p.z);
                            if (d <= checkR) any = 1;
                        }
                    }
                }
                if (!any) {
                    preReject = 1;
                    break;
                }
            }
            if (preReject) continue;

            applySeed(&g, DIM_OVERWORLD, seed);
            Pos spawn = estimateSpawn(&g, NULL);
            if (ctx->query.spawnRadius > 0) {
                double sd = hypot((double)spawn.x, (double)spawn.z);
                if (sd > ctx->query.spawnRadius) continue;
            }

            Hit hits[MAX_NEEDS];
            int ok = 1;
            double closenessSum = 0.0;

            // Check structure needs first (excluding stronghold), then stronghold, then biome needs
            for (int phase = 0; phase < 3 && ok; phase++) {
                for (int n = 0; n < ctx->query.needCount; n++) {
                    const Need *nd = &ctx->query.needs[n];
                    int isBiome = strcmp(nd->type, "biome") == 0;
                    int isStronghold = strcmp(nd->type, "stronghold") == 0;
                    if (phase == 0 && (isBiome || isStronghold)) continue;
                    if (phase == 1 && !isStronghold) continue;
                    if (phase == 2 && !isBiome) continue;

                    if (isStronghold) {
                        StrongholdIter sh;
                        initFirstStronghold(&sh, ctx->mc, seed);
                        int foundSh = 0;
                        for (int sIdx = 0; sIdx < 3; sIdx++) {
                            if (nextStronghold(&sh, &g) <= 0) break;
                            double d = hypot((double)sh.pos.x - spawn.x, (double)sh.pos.z - spawn.z);
                            if (d <= nd->maxDist) {
                                foundSh = 1;
                                snprintf(hits[n].type, sizeof(hits[n].type), "stronghold");
                                int bid = getBiomeAt(&g, 4, sh.pos.x >> 2, 64 >> 2, sh.pos.z >> 2);
                                const char *bn = biome2str(ctx->mc, bid);
                                snprintf(hits[n].biome, sizeof(hits[n].biome), "%s", bn ? bn : "unknown");
                                hits[n].x = sh.pos.x;
                                hits[n].z = sh.pos.z;
                                closenessSum += 1.0 - fmin(1.0, d / nd->maxDist);
                                break;
                            }
                        }
                        if (!foundSh) { ok = 0; break; }
                    } else if (isBiome) {
                        if (!find_nearest_biome(ctx->mc, &g, nd->biome, spawn, nd->maxDist, &hits[n])) {
                            ok = 0;
                            break;
                        }
                        double d = hypot((double)hits[n].x - spawn.x, (double)hits[n].z - spawn.z);
                        closenessSum += 1.0 - fmin(1.0, d / nd->maxDist);
                    } else {
                        int st = parse_structure_type(nd->type);
                        if (st < 0 || !find_nearest_structure(ctx->mc, &g, seed, st, nd->biome, spawn, nd->maxDist, &hits[n])) {
                            ok = 0;
                            break;
                        }
                        double d = hypot((double)hits[n].x - spawn.x, (double)hits[n].z - spawn.z);
                        closenessSum += 1.0 - fmin(1.0, d / nd->maxDist);
                    }
                }
            }
            if (!ok) continue;

            int prefsMatched = 0;
            double divInterest = compute_diversity_and_interest(ctx->mc, &g, spawn, &ctx->query, &prefsMatched);
            double closenessAvg = ctx->query.needCount > 0 ? (closenessSum / ctx->query.needCount) : 0.5;
            double prefRatio = ctx->query.prefCount > 0 ? ((double)prefsMatched / ctx->query.prefCount) : 1.0;
            double score = 0.50 * closenessAvg + 0.20 * prefRatio + 0.30 * divInterest;
            if (score < ctx->minScore) continue;

            pthread_mutex_lock(&ctx->lock);
            if (ctx->emitted < ctx->maxResults) {
                ctx->emitted++;
                printf("{\"seed\":%lld,\"score\":%.3f,\"spawn\":{\"x\":%d,\"z\":%d},\"hits\":[",
                        (long long)(int64_t)seed, score, spawn.x, spawn.z);
                for (int n = 0; n < ctx->query.needCount; n++) {
                    if (n > 0) printf(",");
                    if (strcmp(hits[n].type, "biome") == 0) {
                        printf("{\"type\":\"biome\",\"name\":\"%s\",\"x\":%d,\"z\":%d}",
                                hits[n].biome, hits[n].x, hits[n].z);
                    } else {
                        printf("{\"type\":\"%s\",\"x\":%d,\"z\":%d,\"biome\":\"%s\"}",
                                hits[n].type, hits[n].x, hits[n].z, hits[n].biome);
                    }
                }
                printf("]}\n");
                fflush(stdout);
            }
            pthread_mutex_unlock(&ctx->lock);
        }
    }
    return NULL;
}

int main(int argc, char **argv) {
    const char *mcStr = NULL;
    int64_t startSeed = 1;
    int64_t count = 100000;
    const char *queryPath = NULL;
    int threads = 4;
    int maxResults = 20;
    double minScore = 0.35;

    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--mc") == 0 && i + 1 < argc) {
            mcStr = argv[++i];
        } else if (strcmp(argv[i], "--start") == 0 && i + 1 < argc) {
            startSeed = strtoll(argv[++i], NULL, 10);
        } else if (strcmp(argv[i], "--count") == 0 && i + 1 < argc) {
            count = strtoll(argv[++i], NULL, 10);
        } else if (strcmp(argv[i], "--query") == 0 && i + 1 < argc) {
            queryPath = argv[++i];
        } else if (strcmp(argv[i], "--threads") == 0 && i + 1 < argc) {
            threads = (int)strtol(argv[++i], NULL, 10);
        } else if (strcmp(argv[i], "--max-results") == 0 && i + 1 < argc) {
            maxResults = (int)strtol(argv[++i], NULL, 10);
        } else if (strcmp(argv[i], "--min-score") == 0 && i + 1 < argc) {
            minScore = strtod(argv[++i], NULL);
        }
    }

    if (!mcStr || !queryPath) {
        fprintf(stderr, "{\"error\":\"Usage: cubiomes-cli --mc <version> --start <seed> --count <n> --query query.json [--threads k]\"}\n");
        return 1;
    }

    int mc = str2mc(mcStr);
    if (mc <= 0 || mc < MC_1_18) {
        fprintf(stderr, "{\"error\":\"Unsupported or unrecognized Minecraft version: %s\"}\n", mcStr);
        return 1;
    }

    SearchContext ctx;
    memset(&ctx, 0, sizeof(ctx));
    ctx.mc = mc;
    ctx.startSeed = startSeed;
    ctx.count = count > 0 ? count : 1;
    ctx.threads = threads > 0 && threads <= 32 ? threads : 4;
    ctx.maxResults = maxResults > 0 ? maxResults : 20;
    ctx.minScore = minScore;
    pthread_mutex_init(&ctx.lock, NULL);

    if (!parse_query_file(queryPath, &ctx.query)) {
        fprintf(stderr, "{\"error\":\"Failed to parse query JSON or empty needs: %s\"}\n", queryPath);
        pthread_mutex_destroy(&ctx.lock);
        return 1;
    }

    pthread_t *tids = (pthread_t *)malloc(sizeof(pthread_t) * (size_t)ctx.threads);
    for (int t = 0; t < ctx.threads; t++) {
        pthread_create(&tids[t], NULL, worker_run, &ctx);
    }
    for (int t = 0; t < ctx.threads; t++) {
        pthread_join(tids[t], NULL);
    }
    free(tids);
    pthread_mutex_destroy(&ctx.lock);
    return 0;
}
