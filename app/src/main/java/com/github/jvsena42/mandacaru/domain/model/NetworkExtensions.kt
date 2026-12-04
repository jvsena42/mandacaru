package com.github.jvsena42.mandacaru.domain.model

import com.florestad.Network

fun String.getNetwork() : Network {
    return Network.entries.find { it.name == this } ?: Network.SIGNET
}

fun Network.getRpcPort() : String {
    return when(this) {
        Network.BITCOIN -> Constants.RPC_PORT_MAINNET
        Network.SIGNET -> Constants.RPC_PORT_SIGNET
        Network.TESTNET -> Constants.RPC_PORT_TESTNET
        Network.REGTEST -> Constants.RPC_PORT_REGTEST
        Network.TESTNET4 -> Constants.RPC_PORT_TESTNET_4
    }
}

fun Network.getElectrumPort() : String {
    return when(this) {
        Network.BITCOIN -> Constants.ELECTRUM_PORT_MAINNET
        Network.SIGNET -> Constants.ELECTRUM_PORT_SIGNET
        Network.TESTNET -> Constants.ELECTRUM_PORT_TESTNET
        Network.REGTEST -> Constants.ELECTRUM_PORT_REGTEST
        Network.TESTNET4 -> Constants.ELECTRUM_PORT_TESTNET_4
    }
}
