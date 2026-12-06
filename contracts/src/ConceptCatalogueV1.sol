// SPDX-License-Identifier: Apache-2.0
pragma solidity ^0.8.20;

/**
 * @notice Generated from the pinned PRF concept catalogue. Do not edit by hand.
 * @dev Per-concept hashes use SHA-256 over PRF canonical binary encoding of
 *      each source definition (package-injected :concept/owner is excluded).
 *      IDs are SHA-256 of the UTF-8 namespaced ID, without the leading colon.
 */
library ConceptCatalogueV1 {
    uint256 internal constant CONCEPT_COUNT = 50;
    bytes32 internal constant CATALOGUE_ROOT = 0x96b8e0d5d7a7dc71ad83100481475b7caadc5291fec274fc751dc6efc6b9ed10;

    // :verifiable-assurance/forensic-confidence
    bytes32 internal constant ID_VERIFIABLE_ASSURANCE_FORENSIC_CONFIDENCE =
        0x6eaf1d1c5fa23c792895653bd3b28ccc0c6adc45a00cf7e05f2ab6152e52d0df;
    bytes32 internal constant DEFINITION_VERIFIABLE_ASSURANCE_FORENSIC_CONFIDENCE =
        0xec04a0b0ed7c08795f95fd1064424ce0f69d9527fefb0fbeb4623db36fbf7f3e;

    // :consensus/authority
    bytes32 internal constant ID_CONSENSUS_AUTHORITY =
        0x56eda480328ac6f125e0142058ab0b528460c4d254de2f841c26369e412d35f8;
    bytes32 internal constant DEFINITION_CONSENSUS_AUTHORITY =
        0x2cb838efc587313c177376c4881405e163c25f39b9f92ef03a4a891a86c7b7e6;

    // :consensus/evidence
    bytes32 internal constant ID_CONSENSUS_EVIDENCE =
        0x4a30a7c8dac3e1f1e5fb3e07e4ab2d78835d218d561ad4a608e9c5438078ea4e;
    bytes32 internal constant DEFINITION_CONSENSUS_EVIDENCE =
        0xc01fb5f1edcbc6f632fd23632838b55b034504510f08350229750a8817b1e46b;

    // :consensus/finality
    bytes32 internal constant ID_CONSENSUS_FINALITY =
        0xe32e18be5e674e298c4cecf72d5ac2b956508bbc686217cadc102066910902b9;
    bytes32 internal constant DEFINITION_CONSENSUS_FINALITY =
        0x94f4e88ae997590bdd4c13ae77b8e43e5669df6213136fed47186d7fccbcbd2e;

    // :consensus/escalation
    bytes32 internal constant ID_CONSENSUS_ESCALATION =
        0xfbe3b19a1e1bcd04285c1c8553d0a7f0190c8c8342607e071defeabcc11313ff;
    bytes32 internal constant DEFINITION_CONSENSUS_ESCALATION =
        0xdf6766d46520de10f37f536b0911dc8c64097d64f5d5e0d7b2fafc3010740b5d;

    // :consensus/liveness
    bytes32 internal constant ID_CONSENSUS_LIVENESS =
        0x09fc0d0a294846f602002b84cabb55935ea8240d603e39800bf013853007091f;
    bytes32 internal constant DEFINITION_CONSENSUS_LIVENESS =
        0x8f96a9a82e9ec31fd24b3be0fca3d010ff4301884528c448b0912355d7f4e811;

    // :consensus/legitimacy
    bytes32 internal constant ID_CONSENSUS_LEGITIMACY =
        0xe0fc534675246128a98b385c1c2de4e23aca6432245cf4872c0a92c09bef819b;
    bytes32 internal constant DEFINITION_CONSENSUS_LEGITIMACY =
        0x84cc7cb488724f1e0698a1a161241dd0d9144a6ff4ea544fbac395bfeb555449;

    // :allocation/partial-fill
    bytes32 internal constant ID_ALLOCATION_PARTIAL_FILL =
        0x176519d487532ea9d628ad7efdda32852cab96f3e7e3d1a7eb5fef0e1d19af6e;
    bytes32 internal constant DEFINITION_ALLOCATION_PARTIAL_FILL =
        0x53c4c6fee2cfb67b04173edcb382f1fc8ae862a1a192ade3b4f7a439564bc83e;

    // :allocation/shortfall
    bytes32 internal constant ID_ALLOCATION_SHORTFALL =
        0xba2f0c9b4811c37be92a698fcbd75a65eb91dec6d3800e9da340d3c3d4da51de;
    bytes32 internal constant DEFINITION_ALLOCATION_SHORTFALL =
        0x018f40645bd4bcdf77d6bc17a58db938b60d498051ecb43501c82824d56530f7;

    // :allocation/pro-rata-fairness
    bytes32 internal constant ID_ALLOCATION_PRO_RATA_FAIRNESS =
        0xda5a0d4b91d6e19a300cd95ff155fe96fcf32ddf704b49b5eed84053d78d4c5d;
    bytes32 internal constant DEFINITION_ALLOCATION_PRO_RATA_FAIRNESS =
        0xa596554367dc49d4ada5b3cf2beca506c19662d4bf311fb31172c2019b36dd8e;

    // :allocation/redistribution-fairness
    bytes32 internal constant ID_ALLOCATION_REDISTRIBUTION_FAIRNESS =
        0x7b89c77fe00b3670cc1b296045fd609ea05e0e82370ed0ce0ddf2c6aa77443e0;
    bytes32 internal constant DEFINITION_ALLOCATION_REDISTRIBUTION_FAIRNESS =
        0x6628c168335962dbc53df571cc57d7b362a1479d7148152c2a8a116dba5cea4f;

    // :allocation/deferred-claim
    bytes32 internal constant ID_ALLOCATION_DEFERRED_CLAIM =
        0xbbb0f773bdcfffd671ba828b1cba4b957f4474eb2e4045b336d6c741c3e2ea0e;
    bytes32 internal constant DEFINITION_ALLOCATION_DEFERRED_CLAIM =
        0x553ae2419520cece819da0c06d545d63dad0c975694bb4e4e6c2c8ab5b231838;

    // :allocation/slash-obligation
    bytes32 internal constant ID_ALLOCATION_SLASH_OBLIGATION =
        0xabd4b5d971f9a5b3e06174329a737be0f3b4f1c90708d39f6000b950b1b1e55e;
    bytes32 internal constant DEFINITION_ALLOCATION_SLASH_OBLIGATION =
        0x74c45ffc643accc6c9705b1c91bf1a1f4785b17ff491d6cd05fb2f16433cde06;

    // :decision-quality/solvency-status
    bytes32 internal constant ID_DECISION_QUALITY_SOLVENCY_STATUS =
        0x27ab2ed0bb4bd2c57de1daf08fb954f0f85c78dfd1dad42d7b3caff932a6372f;
    bytes32 internal constant DEFINITION_DECISION_QUALITY_SOLVENCY_STATUS =
        0x2b4fba20da07bbb928c08eaf80e528cd0231d031693861509832ec42337e5d1a;

    // :yield/yield-bearing
    bytes32 internal constant ID_YIELD_YIELD_BEARING =
        0xf3fa44f377dddbc43b87826cf8dc203c52ed925e958232954d6e084ebf0f86c4;
    bytes32 internal constant DEFINITION_YIELD_YIELD_BEARING =
        0x8b2a7466b182648fd86f3c17102cc43234be84df433291172fc65d6af9590505;

    // :attestation/verification
    bytes32 internal constant ID_ATTESTATION_VERIFICATION =
        0x391af037162657430995977c13c09b5565123964c3f2977b454328945012a9e5;
    bytes32 internal constant DEFINITION_ATTESTATION_VERIFICATION =
        0x8ac7ba22038af2d3fa40298d923dd4d10c7cb590926b6853132c576886a68f65;

    // :assurance/pro-rata-evm-v2
    bytes32 internal constant ID_ASSURANCE_PRO_RATA_EVM_V2 =
        0xc04c7b789123b3884d6829e809cd54996138350580217cc0bc7fc6743689fa59;
    bytes32 internal constant DEFINITION_ASSURANCE_PRO_RATA_EVM_V2 =
        0x8259cfb9d2214c1979d1c8971349a5a83a66f0f578c9fa1dcc9c1da5ee80e54b;

    // :forensic/evidence-chain
    bytes32 internal constant ID_FORENSIC_EVIDENCE_CHAIN =
        0x470bae27f273a7113f66902e3b65f648dbbb8a11a92bd92aded6a934aaa487d2;
    bytes32 internal constant DEFINITION_FORENSIC_EVIDENCE_CHAIN =
        0x6f44b455f6afc6908d86eec1c6eee058fe05c05211168d330546c4d9c71ec514;

    // :concept/conservation
    bytes32 internal constant ID_CONCEPT_CONSERVATION =
        0x417d00fe80637653073bb86062f8924eac3d877aadb3d88dfb80cc651e8a1c3c;
    bytes32 internal constant DEFINITION_CONCEPT_CONSERVATION =
        0x6bd77ccb8602ffd29c60c7e0917a08bec8f8a4193c49912714be8b077c357ce2;

    // :concept/confidence
    bytes32 internal constant ID_CONCEPT_CONFIDENCE =
        0x703bb9920c952c36371747c509574cd784af1aedc557ec0af6c5c3e052aeacad;
    bytes32 internal constant DEFINITION_CONCEPT_CONFIDENCE =
        0xc8862f4bbc446060474daf9f2f581143da25f80ba73077f21d0095ca23db52e1;

    // :concept/configuration
    bytes32 internal constant ID_CONCEPT_CONFIGURATION =
        0xb089fdcb60eb35aee57400de4e283f3419350b31378ae32170e1f139081ed698;
    bytes32 internal constant DEFINITION_CONCEPT_CONFIGURATION =
        0x7d6a2b317d3213a7c40d9d45fe1742013410301f4622303ef86955b95c79c5d0;

    // :security/force-authorisation
    bytes32 internal constant ID_SECURITY_FORCE_AUTHORISATION =
        0x279719d8aca46b07f28b882951bee6f99568ec270f07f5410bf102bf264b90bc;
    bytes32 internal constant DEFINITION_SECURITY_FORCE_AUTHORISATION =
        0x16a42242cb1e60fc559fe9ad6d7c05543c7b625a0d01ec39a884304e22d976f0;

    // :governance/proposed-content
    bytes32 internal constant ID_GOVERNANCE_PROPOSED_CONTENT =
        0xf2b6ce78a5a7da9295627575cd918cdb9c8988dcd2cb24eababc92b65223098d;
    bytes32 internal constant DEFINITION_GOVERNANCE_PROPOSED_CONTENT =
        0x12ded9afe4cc75300f57530e0535641e9f97d8b980f0de90dfbe2252d200356e;

    // :governance/proposed-content-root
    bytes32 internal constant ID_GOVERNANCE_PROPOSED_CONTENT_ROOT =
        0x223c2a7a9b626629853b0dc25d43b8830c7cd50ef132bcfc1c2b3b79d9e32a9f;
    bytes32 internal constant DEFINITION_GOVERNANCE_PROPOSED_CONTENT_ROOT =
        0xe8ae05ff9bcf9f218fdbe34ff15e6534adadb1eac14e74a7d15f870c5bbfc0b2;

    // :framework/content-root
    bytes32 internal constant ID_FRAMEWORK_CONTENT_ROOT =
        0x372bdf6c814e449fbe33e41cdeb6ec37d872cc9853b55844ce57f366e1f4426b;
    bytes32 internal constant DEFINITION_FRAMEWORK_CONTENT_ROOT =
        0xc52acd685dfa65e6e9f41ff73fb3cd69caee4a12f64b3a5474d1aadb7956efd7;

    // :framework/registry-entry-hash
    bytes32 internal constant ID_FRAMEWORK_REGISTRY_ENTRY_HASH =
        0x123f6fa919115d4f71f63cb76e85bef7b374c816db5245beafecd54533e6dcb2;
    bytes32 internal constant DEFINITION_FRAMEWORK_REGISTRY_ENTRY_HASH =
        0x3ff0082fcaee9725234c0b6db8a55c598c00057c4f55f05189cb4caed50fa933;

    // :allocation/slash-distribution
    bytes32 internal constant ID_ALLOCATION_SLASH_DISTRIBUTION =
        0xd4ee24f0e733419a3c07c26e699e735b85dcac2610c2e5211719a1f7a3e26f20;
    bytes32 internal constant DEFINITION_ALLOCATION_SLASH_DISTRIBUTION =
        0x167309e48601f7d420c7bff87a315c9be0657cf67a7237ab5ccbbf13a0bf9273;

    // :allocation/bounty-payable
    bytes32 internal constant ID_ALLOCATION_BOUNTY_PAYABLE =
        0x471aa94c1b2950b00e1c80e6d8d6f1a9e5372e77f4edf53f536e22e775c6ced7;
    bytes32 internal constant DEFINITION_ALLOCATION_BOUNTY_PAYABLE =
        0x6123b8e0ce67d08a00aaf41e2db0bd0a74f3d103835b2d3a8d144b1d25117cd0;

    // :allocation/bounty-payable-reserve
    bytes32 internal constant ID_ALLOCATION_BOUNTY_PAYABLE_RESERVE =
        0xc7b703d2388f365a3be025cab69c48ea0ba85cd897b4cf9083894c4e3a7a6182;
    bytes32 internal constant DEFINITION_ALLOCATION_BOUNTY_PAYABLE_RESERVE =
        0x781de7a24275d4040bae1aa4aba12804eb5c2b4d1d0b0d87948510a800f5dab3;

    // :allocation/deferred-class
    bytes32 internal constant ID_ALLOCATION_DEFERRED_CLASS =
        0x69f245958bf37bbd1090e284060d7179393a521b5882f980f3c517de4dc53260;
    bytes32 internal constant DEFINITION_ALLOCATION_DEFERRED_CLASS =
        0xd949b62f3f1719fee95f95bef70ba04468d291b6247729fefd7fc66983d667b5;

    // :mechanism/pro-rata-allocation
    bytes32 internal constant ID_MECHANISM_PRO_RATA_ALLOCATION =
        0x2a7f6c67fb76c676edc7bdf6a723af6421c0ba9de442589185bdca611158382a;
    bytes32 internal constant DEFINITION_MECHANISM_PRO_RATA_ALLOCATION =
        0xab5f65db5a55582e42450a3faaa2176bd9b2f77ba26210a2b73e7620d1a97a9e;

    // :allocation/fractional-remainder
    bytes32 internal constant ID_ALLOCATION_FRACTIONAL_REMAINDER =
        0x5425971cf5cc26704938c11e66acd9dea2bdc63c303f3079ab3537af93215334;
    bytes32 internal constant DEFINITION_ALLOCATION_FRACTIONAL_REMAINDER =
        0xd691273c69169bc8cbccbfe45b8a3906a55f573ca55a391d66a9d17bcbbeb142;

    // :framework/research-command
    bytes32 internal constant ID_FRAMEWORK_RESEARCH_COMMAND =
        0xc1e8a6dc0739f5a5890945d144dd3182c2d3d402e84f3a770495322a83b0d4e1;
    bytes32 internal constant DEFINITION_FRAMEWORK_RESEARCH_COMMAND =
        0xbbd5c8cd64636b638f54172ca7fb8a4e9f10e11e46a02b6b4eb12071b9f5bd66;

    // :framework/outside-option
    bytes32 internal constant ID_FRAMEWORK_OUTSIDE_OPTION =
        0xc2d6878c341f4e41d3b9b215dc628914328788ff8d911d67a95aef8d673dc151;
    bytes32 internal constant DEFINITION_FRAMEWORK_OUTSIDE_OPTION =
        0x8ff2937e9549b127ed1e76ed82a15b6e9db0e120a25f48a8c9c9671746e5dfe7;

    // :framework/incentive
    bytes32 internal constant ID_FRAMEWORK_INCENTIVE =
        0x0b3093842b7bec2cc3774ae56bf1959f68de13a0b9c07964c592624fcef9e0f6;
    bytes32 internal constant DEFINITION_FRAMEWORK_INCENTIVE =
        0x550c9eb53e26fd228aae39355897d82d30aa27b67bb24952d55260a94fe4a2b6;

    // :framework/incentive-compatibility
    bytes32 internal constant ID_FRAMEWORK_INCENTIVE_COMPATIBILITY =
        0x112c678df95a2a641d6e57e6b24b28e22b75a9f8fe2042976789a0ff5d785955;
    bytes32 internal constant DEFINITION_FRAMEWORK_INCENTIVE_COMPATIBILITY =
        0x081c08a3440d6161bfcd99a789cc23f2379c9fdb910f2b042b12de63241aba1c;

    // :framework/held-custody
    bytes32 internal constant ID_FRAMEWORK_HELD_CUSTODY =
        0xdb8ee57b9edc2dc5c586dc7b9aa4a3497005933e6b3d0d701a9a002b5565ec36;
    bytes32 internal constant DEFINITION_FRAMEWORK_HELD_CUSTODY =
        0x4597b4face73319a60eadb64572cdfc0896574e335df0373aec503cbf2652165;

    // :framework/research-assignment
    bytes32 internal constant ID_FRAMEWORK_RESEARCH_ASSIGNMENT =
        0xb4f7e796544de58018ab13c91f69119200bf3b7b121bcc9cecd51c0f8fec498f;
    bytes32 internal constant DEFINITION_FRAMEWORK_RESEARCH_ASSIGNMENT =
        0xd1123132e545d720df1e08de823d2ecde39726b5e1dc08bf4dc0ac508c2b1e2c;

    // :framework/review-member-canonical-indices
    bytes32 internal constant ID_FRAMEWORK_REVIEW_MEMBER_CANONICAL_INDICES =
        0x07c2b49de9156e1ea8e47f577191299b31ea2f9f3c2a25153d9cfb3216906edc;
    bytes32 internal constant DEFINITION_FRAMEWORK_REVIEW_MEMBER_CANONICAL_INDICES =
        0x801ec3de2441e8a907f77f65b8bf858bda5afcbfee354a27e3e218f649f73bc6;

    // :framework/review-certificate
    bytes32 internal constant ID_FRAMEWORK_REVIEW_CERTIFICATE =
        0x10d27ad30c82a27c1853a27e80f975edcfee57de3be353d61cb3cbd8d0f6e56f;
    bytes32 internal constant DEFINITION_FRAMEWORK_REVIEW_CERTIFICATE =
        0x48ee0a89723f9c2afdd54a14306d001082b9a17748a5a3cce7d882a1683e5967;

    // :framework/procedure-execution-witness
    bytes32 internal constant ID_FRAMEWORK_PROCEDURE_EXECUTION_WITNESS =
        0x5e1e1c080127b0f61023427aa0f919cdd5631c0ab8d69113f1d55c2aa235ddd9;
    bytes32 internal constant DEFINITION_FRAMEWORK_PROCEDURE_EXECUTION_WITNESS =
        0xce749fa9fe2540a4d8e33aacaaa55c7ba7e785f9b245180780820e1609ca221f;

    // :framework/protocol-extension-boundary
    bytes32 internal constant ID_FRAMEWORK_PROTOCOL_EXTENSION_BOUNDARY =
        0x63c3a048204a5c3e46447179942e9315d0faf894673030f925c8e87766ccefdd;
    bytes32 internal constant DEFINITION_FRAMEWORK_PROTOCOL_EXTENSION_BOUNDARY =
        0x91298d473143b7e0a2b7ab06a491fc3edf2f89facb8aee22916f8bc59a59394c;

    // :framework/semantic-commitments
    bytes32 internal constant ID_FRAMEWORK_SEMANTIC_COMMITMENTS =
        0x219be504b87633cc3a80fda0a30383737bb01d041b694a65c2a9808bb89199b4;
    bytes32 internal constant DEFINITION_FRAMEWORK_SEMANTIC_COMMITMENTS =
        0xcc1d13ba4a5485493b57b6b83b0b202e761dd3ee0be059fcc3d657fc87107de2;

    // :framework/creation-provenance
    bytes32 internal constant ID_FRAMEWORK_CREATION_PROVENANCE =
        0x9595d1dcf7f28f198ebca310b1a857a6ba25f6d86ee64e783dec77dda349df1d;
    bytes32 internal constant DEFINITION_FRAMEWORK_CREATION_PROVENANCE =
        0x843ff35ce15ec497dc4fad0e82d146cbecbfc5d24cac1b3e6c7b3dc2a7652207;

    // :framework/evidence-policy
    bytes32 internal constant ID_FRAMEWORK_EVIDENCE_POLICY =
        0x046d28af3580f0fc8083e8c1032613436929b448465d009ea8e2f83f2f3391a3;
    bytes32 internal constant DEFINITION_FRAMEWORK_EVIDENCE_POLICY =
        0x4f1fbabc83ced2834620c6cfc408411013a9ed1fd136f83ab361ec5a19fb7370;

    // :framework/currency
    bytes32 internal constant ID_FRAMEWORK_CURRENCY =
        0x6f51bae366c13ecb6791261588dbc379a10d3463de304d4643c7734db2a66570;
    bytes32 internal constant DEFINITION_FRAMEWORK_CURRENCY =
        0xc507265a868ade7a2080f0e12593497c4311dc2614410382b0bcaa66d06b2aa1;

    // :framework/privacy-policy
    bytes32 internal constant ID_FRAMEWORK_PRIVACY_POLICY =
        0x5dfdb648801c3bc2b74a19194a4f84fc57ed643e7a2694c75307421c70e4e37c;
    bytes32 internal constant DEFINITION_FRAMEWORK_PRIVACY_POLICY =
        0xfbcace7dbcf4039d87acd9d4f8986e3d85ac6235cf964fabc5bd8234d6ae2960;

    // :framework/current-privacy-policy
    bytes32 internal constant ID_FRAMEWORK_CURRENT_PRIVACY_POLICY =
        0x30491627c261d58ca8d635d0ae58c03a1910ab2a765fa0b1416cb0529ae25746;
    bytes32 internal constant DEFINITION_FRAMEWORK_CURRENT_PRIVACY_POLICY =
        0xeb1e75c64bac199832283b928bd3a59b613074d7eda062c91aee58aee5869db4;

    // :framework/source-creation
    bytes32 internal constant ID_FRAMEWORK_SOURCE_CREATION =
        0x8a1076bb2b33371a8409daf3422895e92299d73bd9e8ef733e71946aff336858;
    bytes32 internal constant DEFINITION_FRAMEWORK_SOURCE_CREATION =
        0xf38c7e21f0814f4b6cd8cbefac0d69583e3301578ed820ba03f3feb3ec471daa;

    // :assurance/evidence-backed-classification
    bytes32 internal constant ID_ASSURANCE_EVIDENCE_BACKED_CLASSIFICATION =
        0x736b316bfb1067d40886c674c2e9f715b1db3ad6be6be632d71046d185dad09b;
    bytes32 internal constant DEFINITION_ASSURANCE_EVIDENCE_BACKED_CLASSIFICATION =
        0x6f853a2e357203efc5f15117ffcd5016a524dccea48de02403a971014d0c0fda;

    error IndexOutOfBounds(uint256 index);

    function conceptIdAt(uint256 index) internal pure returns (bytes32) {
        if (index == 0) return ID_VERIFIABLE_ASSURANCE_FORENSIC_CONFIDENCE;
        if (index == 1) return ID_CONSENSUS_AUTHORITY;
        if (index == 2) return ID_CONSENSUS_EVIDENCE;
        if (index == 3) return ID_CONSENSUS_FINALITY;
        if (index == 4) return ID_CONSENSUS_ESCALATION;
        if (index == 5) return ID_CONSENSUS_LIVENESS;
        if (index == 6) return ID_CONSENSUS_LEGITIMACY;
        if (index == 7) return ID_ALLOCATION_PARTIAL_FILL;
        if (index == 8) return ID_ALLOCATION_SHORTFALL;
        if (index == 9) return ID_ALLOCATION_PRO_RATA_FAIRNESS;
        if (index == 10) return ID_ALLOCATION_REDISTRIBUTION_FAIRNESS;
        if (index == 11) return ID_ALLOCATION_DEFERRED_CLAIM;
        if (index == 12) return ID_ALLOCATION_SLASH_OBLIGATION;
        if (index == 13) return ID_DECISION_QUALITY_SOLVENCY_STATUS;
        if (index == 14) return ID_YIELD_YIELD_BEARING;
        if (index == 15) return ID_ATTESTATION_VERIFICATION;
        if (index == 16) return ID_ASSURANCE_PRO_RATA_EVM_V2;
        if (index == 17) return ID_FORENSIC_EVIDENCE_CHAIN;
        if (index == 18) return ID_CONCEPT_CONSERVATION;
        if (index == 19) return ID_CONCEPT_CONFIDENCE;
        if (index == 20) return ID_CONCEPT_CONFIGURATION;
        if (index == 21) return ID_SECURITY_FORCE_AUTHORISATION;
        if (index == 22) return ID_GOVERNANCE_PROPOSED_CONTENT;
        if (index == 23) return ID_GOVERNANCE_PROPOSED_CONTENT_ROOT;
        if (index == 24) return ID_FRAMEWORK_CONTENT_ROOT;
        if (index == 25) return ID_FRAMEWORK_REGISTRY_ENTRY_HASH;
        if (index == 26) return ID_ALLOCATION_SLASH_DISTRIBUTION;
        if (index == 27) return ID_ALLOCATION_BOUNTY_PAYABLE;
        if (index == 28) return ID_ALLOCATION_BOUNTY_PAYABLE_RESERVE;
        if (index == 29) return ID_ALLOCATION_DEFERRED_CLASS;
        if (index == 30) return ID_MECHANISM_PRO_RATA_ALLOCATION;
        if (index == 31) return ID_ALLOCATION_FRACTIONAL_REMAINDER;
        if (index == 32) return ID_FRAMEWORK_RESEARCH_COMMAND;
        if (index == 33) return ID_FRAMEWORK_OUTSIDE_OPTION;
        if (index == 34) return ID_FRAMEWORK_INCENTIVE;
        if (index == 35) return ID_FRAMEWORK_INCENTIVE_COMPATIBILITY;
        if (index == 36) return ID_FRAMEWORK_HELD_CUSTODY;
        if (index == 37) return ID_FRAMEWORK_RESEARCH_ASSIGNMENT;
        if (index == 38) return ID_FRAMEWORK_REVIEW_MEMBER_CANONICAL_INDICES;
        if (index == 39) return ID_FRAMEWORK_REVIEW_CERTIFICATE;
        if (index == 40) return ID_FRAMEWORK_PROCEDURE_EXECUTION_WITNESS;
        if (index == 41) return ID_FRAMEWORK_PROTOCOL_EXTENSION_BOUNDARY;
        if (index == 42) return ID_FRAMEWORK_SEMANTIC_COMMITMENTS;
        if (index == 43) return ID_FRAMEWORK_CREATION_PROVENANCE;
        if (index == 44) return ID_FRAMEWORK_EVIDENCE_POLICY;
        if (index == 45) return ID_FRAMEWORK_CURRENCY;
        if (index == 46) return ID_FRAMEWORK_PRIVACY_POLICY;
        if (index == 47) return ID_FRAMEWORK_CURRENT_PRIVACY_POLICY;
        if (index == 48) return ID_FRAMEWORK_SOURCE_CREATION;
        if (index == 49) return ID_ASSURANCE_EVIDENCE_BACKED_CLASSIFICATION;
        revert IndexOutOfBounds(index);
    }

    function definitionHashAt(uint256 index) internal pure returns (bytes32) {
        if (index == 0) return DEFINITION_VERIFIABLE_ASSURANCE_FORENSIC_CONFIDENCE;
        if (index == 1) return DEFINITION_CONSENSUS_AUTHORITY;
        if (index == 2) return DEFINITION_CONSENSUS_EVIDENCE;
        if (index == 3) return DEFINITION_CONSENSUS_FINALITY;
        if (index == 4) return DEFINITION_CONSENSUS_ESCALATION;
        if (index == 5) return DEFINITION_CONSENSUS_LIVENESS;
        if (index == 6) return DEFINITION_CONSENSUS_LEGITIMACY;
        if (index == 7) return DEFINITION_ALLOCATION_PARTIAL_FILL;
        if (index == 8) return DEFINITION_ALLOCATION_SHORTFALL;
        if (index == 9) return DEFINITION_ALLOCATION_PRO_RATA_FAIRNESS;
        if (index == 10) return DEFINITION_ALLOCATION_REDISTRIBUTION_FAIRNESS;
        if (index == 11) return DEFINITION_ALLOCATION_DEFERRED_CLAIM;
        if (index == 12) return DEFINITION_ALLOCATION_SLASH_OBLIGATION;
        if (index == 13) return DEFINITION_DECISION_QUALITY_SOLVENCY_STATUS;
        if (index == 14) return DEFINITION_YIELD_YIELD_BEARING;
        if (index == 15) return DEFINITION_ATTESTATION_VERIFICATION;
        if (index == 16) return DEFINITION_ASSURANCE_PRO_RATA_EVM_V2;
        if (index == 17) return DEFINITION_FORENSIC_EVIDENCE_CHAIN;
        if (index == 18) return DEFINITION_CONCEPT_CONSERVATION;
        if (index == 19) return DEFINITION_CONCEPT_CONFIDENCE;
        if (index == 20) return DEFINITION_CONCEPT_CONFIGURATION;
        if (index == 21) return DEFINITION_SECURITY_FORCE_AUTHORISATION;
        if (index == 22) return DEFINITION_GOVERNANCE_PROPOSED_CONTENT;
        if (index == 23) return DEFINITION_GOVERNANCE_PROPOSED_CONTENT_ROOT;
        if (index == 24) return DEFINITION_FRAMEWORK_CONTENT_ROOT;
        if (index == 25) return DEFINITION_FRAMEWORK_REGISTRY_ENTRY_HASH;
        if (index == 26) return DEFINITION_ALLOCATION_SLASH_DISTRIBUTION;
        if (index == 27) return DEFINITION_ALLOCATION_BOUNTY_PAYABLE;
        if (index == 28) return DEFINITION_ALLOCATION_BOUNTY_PAYABLE_RESERVE;
        if (index == 29) return DEFINITION_ALLOCATION_DEFERRED_CLASS;
        if (index == 30) return DEFINITION_MECHANISM_PRO_RATA_ALLOCATION;
        if (index == 31) return DEFINITION_ALLOCATION_FRACTIONAL_REMAINDER;
        if (index == 32) return DEFINITION_FRAMEWORK_RESEARCH_COMMAND;
        if (index == 33) return DEFINITION_FRAMEWORK_OUTSIDE_OPTION;
        if (index == 34) return DEFINITION_FRAMEWORK_INCENTIVE;
        if (index == 35) return DEFINITION_FRAMEWORK_INCENTIVE_COMPATIBILITY;
        if (index == 36) return DEFINITION_FRAMEWORK_HELD_CUSTODY;
        if (index == 37) return DEFINITION_FRAMEWORK_RESEARCH_ASSIGNMENT;
        if (index == 38) return DEFINITION_FRAMEWORK_REVIEW_MEMBER_CANONICAL_INDICES;
        if (index == 39) return DEFINITION_FRAMEWORK_REVIEW_CERTIFICATE;
        if (index == 40) return DEFINITION_FRAMEWORK_PROCEDURE_EXECUTION_WITNESS;
        if (index == 41) return DEFINITION_FRAMEWORK_PROTOCOL_EXTENSION_BOUNDARY;
        if (index == 42) return DEFINITION_FRAMEWORK_SEMANTIC_COMMITMENTS;
        if (index == 43) return DEFINITION_FRAMEWORK_CREATION_PROVENANCE;
        if (index == 44) return DEFINITION_FRAMEWORK_EVIDENCE_POLICY;
        if (index == 45) return DEFINITION_FRAMEWORK_CURRENCY;
        if (index == 46) return DEFINITION_FRAMEWORK_PRIVACY_POLICY;
        if (index == 47) return DEFINITION_FRAMEWORK_CURRENT_PRIVACY_POLICY;
        if (index == 48) return DEFINITION_FRAMEWORK_SOURCE_CREATION;
        if (index == 49) return DEFINITION_ASSURANCE_EVIDENCE_BACKED_CLASSIFICATION;
        revert IndexOutOfBounds(index);
    }
}
