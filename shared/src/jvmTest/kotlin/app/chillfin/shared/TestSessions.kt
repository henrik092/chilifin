package app.chillfin.shared

import app.chillfin.shared.auth.Session
import app.chillfin.shared.store.StoredServer
import app.chillfin.shared.store.StoredUser

fun testSession(api: FakeApiClient = FakeApiClient()) =
    Session(StoredServer("server-1", "Test server", api.baseUrl!!), StoredUser(Ids.USER, "tester"), api)
