//
//  PinnedWeights.swift
//  M1K3MLX
//
//  GENERATED — do not hand-edit. Regenerate with:
//      python3 macos/tools/weights/pin_weights.py
//
//  The manifest WeightIntegrity checks downloaded weights against. It
//  lives in our source, under review, on purpose: fetching the expected
//  digest from the same host that serves the file proves nothing, since
//  whoever can swap the file can swap its published hash too.
//
//  Each digest was computed from a local snapshot that had been run and
//  evaluated, then cross-checked against HuggingFace's published LFS oid
//  where one exists. The generator hard-stops on any disagreement.
//
//  Changing a pin is a deliberate act: it means shipping different
//  weights, and it should be reviewed like any other behaviour change.
//

import Foundation

/// The shipped weight manifest. Repos absent from this table load
/// unverified by design — see `WeightIntegrity.Verdict.unpinned`.
public enum PinnedWeights {
    public static let all: [String: WeightIntegrity.Pin] = [
        "LiquidAI/LFM3-1.7B-MLX-4bit": .init(
            revision: "91f34088d6946482cbcae11b85d4657093618c34",
            files: [
                "LICENSE": .init(size: 10574, sha256: "4d28ca14dedc0b3d0fcc2b3339f0e79931faa33874f3d24f522183a8fc70068c"),
                "README.md": .init(size: 4634, sha256: "95463484e692759e73dcc7383ec41115d23f710480471a79f0ca0b210497a6a3"),
                "chat_template.jinja": .init(size: 12143, sha256: "306497f109439afcfa248f4ef5800601de24942e2981d632ae63fc5c070ceb12"),
                "config.json": .init(size: 2423, sha256: "7df2ea819f9a31b770192a0a9dc1b7953a7dd8c41b816cc3905bbec99ef332bd"),
                "configuration_lfm3.py": .init(size: 6113, sha256: "176cced35657aedfea7d7002221360582d1c05fcaca882c21508bc3a73b282e5"),
                "generation_config.json": .init(size: 328, sha256: "0095ba7158e938b1e2d3082d412f00d8be85e42cbbd7608b63866f7a081cf270"),
                "lfm3_conv.py": .init(size: 8532, sha256: "80d4a985382a22774212759248a6b4c737bfbf9c2a47b3dd7f797dda748e4bb4"),
                "model.safetensors": .init(size: 973_083_386, sha256: "1be5bf672013cd91aa62148f77c5eea8d2784a95845d5fe826e08c7b84823815"),
                "model.safetensors.index.json": .init(size: 50700, sha256: "2c8b88e25f6a1055164dd051436b170872200047bce4b3ec5f2a58f6ef929a75"),
                "modeling_lfm3.py": .init(size: 42359, sha256: "e8cd5254ea99ce6bd731b57b10908c2e8b5010ce8315341f895a38484885eeab"),
                "special_tokens_map.json": .init(size: 92, sha256: "7946f864cbfb62a1b041bda937244210a1a87f4a6cab3a48b791131b2cd57f88"),
                "tokenizer.json": .init(size: 17_908_634, sha256: "41927bd314d17d7d7fadb44e10cd0919f7b71528d7741596d8cbd15c6945ec44"),
                "tokenizer_config.json": .init(size: 1859, sha256: "b77214b9f12be74b9e5e1dab35d7dace077a31be969314bf38866fd6c8163853"),
            ]
        ),
        "mlx-community/LFM2.5-1.2B-Instruct-4bit": .init(
            revision: "dee2f8a2786e6648bb644a7ca40652842490034b",
            files: [
                "chat_template.jinja": .init(size: 1836, sha256: "3acb41f339d069a43037e6b9a9715cbeece8874eb25a7cabf1a33903d7724d6d"),
                "config.json": .init(size: 1572, sha256: "3201758c1b68e92a8102583626b0d76f70ff4c6fc2e2b99d32e96cdbe6788cea"),
                "generation_config.json": .init(size: 132, sha256: "5ffd97da1dec4308543894569662d96e923ed01f7a9d8c7ff5aea7f800738cbd"),
                "model.safetensors": .init(size: 658_540_250, sha256: "d837f243744bbdbe7dd032f90b482a1c45d5b6035b25c1d7804d0f4c74b5c004"),
                "model.safetensors.index.json": .init(size: 23414, sha256: "3074009e9be56358bf8edc25354572cbca2b5a625e02f8a2c2789a656f51f5a1"),
                "special_tokens_map.json": .init(size: 434, sha256: "742aefe2b7dec496e8caffdba03a75d0c1a9925d53bd3f3e0d388c96b591b6f4"),
                "tokenizer.json": .init(size: 4_733_389, sha256: "df1d8d5ec5d091b460562ffd545e4a5e91d17d4a0db7ebe733be34ed374377bd"),
                "tokenizer_config.json": .init(size: 92225, sha256: "2a52ec012d3df831ba434b081bef3726a6ee22501f062ad8353c557a0cfa0d01"),
            ]
        ),
        "mlx-community/Qwen3.5-4B-MLX-4bit": .init(
            revision: "32f3e8ecf65426fc3306969496342d504bfa13f3",
            files: [
                "chat_template.jinja": .init(size: 7756, sha256: "a4aee8afcf2e0711942cf848899be66016f8d14a889ff9ede07bca099c28f715"),
                "config.json": .init(size: 3366, sha256: "f3efc81b2ea8d96a45301037d3ccccbcccdef44a961845c87f286aaddbc6eaaa"),
                "model.safetensors": .init(size: 3_034_300_695, sha256: "5fb9acd0246866381cf8c5c354c6db1019f6498eec4ccb4f5edcc71ffeacb2db"),
                "model.safetensors.index.json": .init(size: 101_944, sha256: "52e534c41f7b97708329c85f762e5882bf48bd5955a422c6ae74eba321e6048a"),
                "preprocessor_config.json": .init(size: 390, sha256: "27225450ac9c6529872ee1924fcb0962ff5634834f817040f444118116f4e516"),
                "processor_config.json": .init(size: 1300, sha256: "14932921ca485d458a04dafd8069fbb0a4505622a48208d19ed247115801385b"),
                "tokenizer.json": .init(size: 19_989_343, sha256: "87a7830d63fcf43bf241c3c5242e96e62dd3fdc29224ca26fed8ea333db72de4"),
                "tokenizer_config.json": .init(size: 1139, sha256: "e98f1901ac6f0adff67b1d540bfa0c36ac1a0cf59eb72ed78146ef89aafa1182"),
                "video_preprocessor_config.json": .init(size: 385, sha256: "7768af27c1fafa9cc9011c1dc20067e03f8915e03b63504550e11d5066986d13"),
                "vocab.json": .init(size: 6_722_759, sha256: "ce99b4cb2983d118806ce0a8b777a35b093e2000a503ebde25853284c9dfa003"),
            ]
        ),
        "mlx-community/embeddinggemma-2-8bit": .init(
            revision: "7505ef2f8ddef45efef6d060865f27989b3c9cec",
            files: [
                "1_Pooling/config.json": .init(size: 90, sha256: "8759bdf7c77efc7df7723f64856a593c8943b71ee38baf2a88771fbaf78438f9"),
                "2_Normalize/config.json": .init(size: 97, sha256: "cdb09dfca347a56aa2d691744e38d5ad3c7cbc2834e7181272b9a15328b82524"),
                "README.md": .init(size: 4624, sha256: "4e36f109f3614c4a089c3e6871c69cc314a7e580e0c7b11ab2a9037c9402ef6e"),
                "chat_template.jinja": .init(size: 1016, sha256: "4b852efc0b9960283e735363331e6f325b33bc74bdbaa076f595bc4e9b94d85e"),
                "config.json": .init(size: 5463, sha256: "35e55812554bf172f9321f5c6a25d58810432db9eeeb38094723a04e8d3dd9af"),
                "config_sentence_transformers.json": .init(size: 1565, sha256: "031e56a498d33c349ab489a21885bcfe25b4fcba841149dc99e1e90d4a7c28f5"),
                "model.safetensors": .init(size: 1_234_238_431, sha256: "6b7e97f9687ad422ab3625a1cdf6002892187d7dd04d01b2a09253fa1e5d4cfd"),
                "model.safetensors.index.json": .init(size: 153_721, sha256: "f7244e4a2294cec8281fd884ab93e0a1df53a24bd4de8ac9e5882743bd1c502c"),
                "modules.json": .init(size: 413, sha256: "3d02572a0455b832de67fb8e63a54981bc7e8b46e337c95e917bd8122a533bfd"),
                "preprocessor_config.json": .init(size: 511, sha256: "ea2ae257e901064abdd98dceb19f2b0da06af600bed15e0f99f5c85c37ee9d78"),
                "processor_config.json": .init(size: 1788, sha256: "168f6a08522f3ce5dea596d94d003af2fd691742d4f41fe1f9d8cce76bfbf69c"),
                "sentence_bert_config.json": .init(size: 747, sha256: "b1bcd9f2dce3ae863b359e87d0710b5dbc3314a59ecb4e2f97c7778fc8e4b228"),
                "tokenizer.json": .init(size: 32_170_510, sha256: "4d777ef5bdc1aa36227abdfb77c3e49e7b9c892d16e1b6bda41c393504828be4"),
                "tokenizer_config.json": .init(size: 1599, sha256: "17bd5d6e9364ca49a534e1502076593317c298d4a663623091ed45388f004874"),
                "validation.json": .init(size: 2417, sha256: "7d8681a0a27d61cbad9b25bf788bc553a1345f153860c4b31c98b10906bbcac1"),
            ]
        ),
        "mlx-community/gemma-4-12B-it-4bit": .init(
            revision: "73bcf09092aa277861d5a191b989b666f7f32e8f",
            files: [
                // NOT the snapshot's template: Gemma4TemplateFix installs
                // Google's 2026-07-09 canonical over the stale 2026-06-03 one
                // BEFORE the scan runs, so the manifest pins the healed bytes
                // (vendored resource, sha re-verified on every read).
                "chat_template.jinja": .init(size: 18683, sha256: "ae53464bf3be25802b3a5b37def7fd89667067d7577049b3b2d74c4d8de4c6d4"),
                "config.json": .init(size: 5415, sha256: "fbc1c1cb48ed86ec98482b2d41f5a03d3991aba74b7c29a93d430761e6518a38"),
                "generation_config.json": .init(size: 260, sha256: "a8349d9bd64cc5841297fcb5002f0fdc4749c473c8f1b10ea337f9ce4ee7014e"),
                "model-00001-of-00002.safetensors": .init(size: 5_351_756_584, sha256: "0d58feed0c98a69c07317b4481aeae5ab2785f12a496ea96ab24c4842808de78"),
                "model-00002-of-00002.safetensors": .init(size: 1_389_282_927, sha256: "5b00a1bcb596ce6e827b4cdea6ecf2a0f35bb01306eb87c1ea4b3bcde36c7755"),
                "model.safetensors.index.json": .init(size: 135_329, sha256: "9ac99e7a6cf3e4d40eb8df01644fe9c04036ace94f3389df35db9d9449758516"),
                "processor_config.json": .init(size: 868, sha256: "016a1db9c4f41ea0c61919c46855ea5e7c45c6e4ae4bfbedfb5b6bed79a2fe92"),
                "tokenizer.json": .init(size: 32_169_626, sha256: "cc8d3a0ce36466ccc1278bf987df5f71db1719b9ca6b4118264f45cb627bfe0f"),
                "tokenizer_config.json": .init(size: 2719, sha256: "fc1384a911d2c9860ac07bc3ceafff20bff26695991744b7dbe5e1e4522bfa57"),
            ]
        ),
    ]

    /// Which download root each pinned repo belongs under. LLM weights
    /// and embedder weights live in genuinely different places (the 2.x
    /// layout, preserved so existing caches keep working), so anything
    /// installing files has to know which — assuming one base puts the
    /// embedder where its loader never looks.
    public static let bases: [String: WeightIntegrity.DownloadBase] = [
        "LiquidAI/LFM3-1.7B-MLX-4bit": .llm,
        "mlx-community/LFM2.5-1.2B-Instruct-4bit": .llm,
        "mlx-community/Qwen3.5-4B-MLX-4bit": .llm,
        "mlx-community/embeddinggemma-2-8bit": .embedder,
        "mlx-community/gemma-4-12B-it-4bit": .llm,
    ]

    /// The pin for `repoID`, or nil when the repo ships unpinned.
    public static func pin(for repoID: String) -> WeightIntegrity.Pin? {
        all[repoID]
    }

    /// The download root for `repoID`, or nil when the repo is unpinned.
    public static func downloadBase(for repoID: String) -> WeightIntegrity.DownloadBase? {
        bases[repoID]
    }
}
