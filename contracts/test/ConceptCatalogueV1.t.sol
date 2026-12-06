// SPDX-License-Identifier: Apache-2.0
pragma solidity ^0.8.20;

import {ConceptCatalogueV1} from "../src/ConceptCatalogueV1.sol";

contract ConceptCatalogueV1Harness {
    function root() external pure returns (bytes32) {
        return ConceptCatalogueV1.CATALOGUE_ROOT;
    }

    function count() external pure returns (uint256) {
        return ConceptCatalogueV1.CONCEPT_COUNT;
    }

    function conceptIdAt(uint256 index) external pure returns (bytes32) {
        return ConceptCatalogueV1.conceptIdAt(index);
    }

    function definitionHashAt(uint256 index) external pure returns (bytes32) {
        return ConceptCatalogueV1.definitionHashAt(index);
    }
}

contract ConceptCatalogueV1Test {
    ConceptCatalogueV1Harness private catalogue;

    function setUp() public {
        catalogue = new ConceptCatalogueV1Harness();
    }

    function testRootAndCountMatchPinnedCatalogue() public view {
        require(
            catalogue.root() == 0x96b8e0d5d7a7dc71ad83100481475b7caadc5291fec274fc751dc6efc6b9ed10,
            "catalogue root mismatch"
        );
        require(catalogue.count() == 50, "concept count mismatch");
    }

    function testEveryLookupReturnsNonzeroUniqueValues() public view {
        for (uint256 i; i < catalogue.count(); ++i) {
            bytes32 id = catalogue.conceptIdAt(i);
            bytes32 definitionHash = catalogue.definitionHashAt(i);
            require(id != bytes32(0), "zero concept ID");
            require(definitionHash != bytes32(0), "zero definition hash");
            for (uint256 j; j < i; ++j) {
                require(catalogue.conceptIdAt(j) != id, "duplicate concept ID");
            }
        }
    }

    function testIdLookupRejectsOutOfBounds() public {
        (bool ok,) = address(catalogue).call(abi.encodeWithSelector(catalogue.conceptIdAt.selector, catalogue.count()));
        require(!ok, "out-of-bounds ID lookup succeeded");
    }

    function testDefinitionLookupRejectsOutOfBounds() public {
        (bool ok,) =
            address(catalogue).call(abi.encodeWithSelector(catalogue.definitionHashAt.selector, catalogue.count()));
        require(!ok, "out-of-bounds definition lookup succeeded");
    }
}
