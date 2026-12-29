/* Minimal librime C API tool for compiling and checking the yan_t9 schema. */
#define _POSIX_C_SOURCE 200809L
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <rime_api.h>

static void die(const char *msg) { fprintf(stderr, "%s\n", msg); exit(1); }

int main(int argc, char **argv) {
    if (argc < 3) die("usage: rime_tool deploy PROFILE | query PROFILE KEYS [USER_DIR]");
    const char *mode = argv[1];
    const char *profile = argv[2];
    const char *user = argc >= 5 ? argv[4] : profile;
    RimeApi *api = rime_get_api();
    if (!api) die("rime_get_api failed");
    RIME_STRUCT(RimeTraits, traits);
    traits.shared_data_dir = profile;
    traits.user_data_dir = user;
    traits.app_name = "rime.yan-t9-tool";
    traits.min_log_level = 0;
    traits.log_dir = "";
    api->setup(&traits);
    if (strcmp(mode, "deploy") == 0) {
        api->deployer_initialize(&traits);
        if (!api->deploy()) die("RimeDeploy failed");
        api->finalize();
        return 0;
    }
    if (strcmp(mode, "query") != 0 || argc < 4) die("bad mode");
    api->initialize(&traits);
    RimeSessionId sid = api->create_session();
    if (!sid || !api->select_schema(sid, "yan_t9")) die("could not load schema");
    const char *keys = argv[3];
    if (!api->set_input(sid, keys)) die("set_input failed");
    RimeCandidateListIterator it = {0};
    int n = 0;
    printf("input=%s\n", api->get_input(sid));
    if (api->candidate_list_begin(sid, &it)) {
        while (api->candidate_list_next(&it) && n < 32) {
            printf("%d\t%s\n", ++n, it.candidate.text);
        }
        api->candidate_list_end(&it);
    }
    api->destroy_session(sid);
    api->finalize();
    return 0;
}
