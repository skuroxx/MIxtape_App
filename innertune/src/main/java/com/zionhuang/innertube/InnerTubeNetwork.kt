// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (c) Mixtape & InnerTune contributors
// Mixtape addition to :innertune (see innertune/LICENSE-InnerTune-GPL3).

package com.zionhuang.innertube

import okhttp3.OkHttpClient

/** Lets the host app hand InnerTune its shared OkHttp client (DNS fallback, retries). Set before first use of [YouTube]. */
object InnerTubeNetwork {
    @Volatile
    var client: OkHttpClient? = null
}
