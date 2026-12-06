package app.chilifin.shared

import app.chilifin.shared.auth.Session
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser

fun testSession(api: FakeApiClient = FakeApiClient()) =
    Session(StoredServer("server-1", "Test server", api.baseUrl!!), StoredUser(Ids.USER, "tester"), api)
