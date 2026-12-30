package me.inkdye.vivoksu.data.repository

import me.inkdye.vivoksu.data.model.AppInfo
import me.inkdye.vivoksu.data.model.AppList

interface SuperUserRepository {
    suspend fun getAppList(): Result<AppList>
    suspend fun refreshProfiles(currentApps: List<AppInfo>): Result<List<AppInfo>>
}
