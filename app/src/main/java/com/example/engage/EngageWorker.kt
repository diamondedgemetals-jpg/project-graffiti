package com.example.engage

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.example.data.SavedGraffiti
import com.example.model.AppNavigationPage
import com.example.model.WildstyleTemplate
import com.google.android.engage.common.datamodel.ClusterType
import com.google.android.engage.service.AppEngageErrorCode
import com.google.android.engage.service.AppEngageException
import com.google.android.engage.service.AppEngagePublishClient
import com.google.android.engage.service.AppEngagePublishStatusCode
import com.google.android.engage.service.PublishStatusRequest
import com.google.android.engage.service.ServiceAvailabilityRequest
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await

class EngageWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    private val client: AppEngagePublishClient =
        clientFactoryForTest?.invoke(context) ?: AppEngagePublishClient(context)
    private val executor = EngagePublishingExecutor(context, client)

    override suspend fun doWork(): Result {
        val publishType = inputData.getString(Constants.PUBLISH_TYPE_KEY)
            ?: Constants.PUBLISH_TYPE_RECOMMENDATIONS
        return executor.execute(publishType = publishType, runAttemptCount = runAttemptCount)
    }

    companion object {
        internal var clientFactoryForTest: ((Context) -> AppEngagePublishClient)? = null
        internal var recommendationsOverrideForTest: (() -> List<WildstyleTemplate>)? = null
        internal var featuredWorkspacesOverrideForTest: (() -> List<AppNavigationPage>)? = null
        internal var featuredPresetsOverrideForTest: (() -> List<WildstyleTemplate>)? = null
        internal var continuationOverrideForTest: (() -> List<SavedGraffiti>)? = null

        internal fun resetForTest() {
            clientFactoryForTest = null
            recommendationsOverrideForTest = null
            featuredWorkspacesOverrideForTest = null
            featuredPresetsOverrideForTest = null
            continuationOverrideForTest = null
        }
    }
}

internal class EngagePublishingExecutor(
    context: Context,
    private val client: AppEngagePublishClient
) {
    private val clusterRequestFactory = ClusterRequestFactory(context)

    suspend fun execute(
        publishType: String,
        runAttemptCount: Int = 0
    ): ListenableWorker.Result {
        if (runAttemptCount > Constants.MAX_PUBLISHING_ATTEMPTS) {
            updatePublishStatus(AppEngagePublishStatusCode.NOT_PUBLISHED_SERVICE_ERROR)
            return ListenableWorker.Result.failure()
        }

        val intendedClusterType = when (publishType) {
            Constants.PUBLISH_TYPE_RECOMMENDATIONS -> ClusterType.TYPE_RECOMMENDATION
            Constants.PUBLISH_TYPE_FEATURED -> ClusterType.TYPE_FEATURED
            Constants.PUBLISH_TYPE_CONTINUATION -> ClusterType.TYPE_CONTINUATION
            Constants.PUBLISH_TYPE_USER_ACCOUNT_MANAGEMENT -> ClusterType.TYPE_ENGAGEMENT
            else -> ClusterType.TYPE_UNKNOWN
        }

        if (intendedClusterType != ClusterType.TYPE_UNKNOWN) {
            try {
                val request = ServiceAvailabilityRequest.Builder()
                    .addIntendedClusterType(intendedClusterType)
                    .build()
                val availabilityMap = client.isServiceAvailable(request).await()
                if (availabilityMap[intendedClusterType] != true) {
                    Log.d(TAG, "Service is not available for cluster type: $intendedClusterType")
                    return ListenableWorker.Result.failure()
                }
            } catch (e: Exception) {
                Log.w(TAG, "isServiceAvailable check failed: ${e.message}")
                return ListenableWorker.Result.failure()
            }
        }

        return when (publishType) {
            Constants.PUBLISH_TYPE_RECOMMENDATIONS -> publishRecommendations()
            Constants.PUBLISH_TYPE_FEATURED -> publishFeatured()
            Constants.PUBLISH_TYPE_CONTINUATION -> publishContinuation()
            Constants.PUBLISH_TYPE_USER_ACCOUNT_MANAGEMENT -> publishUserAccountManagement()
            else -> ListenableWorker.Result.failure()
        }
    }

    private suspend fun publishRecommendations(): ListenableWorker.Result {
        val items = EngageWorker.recommendationsOverrideForTest?.invoke()
            ?: clusterRequestFactory.getRecommendationsData()
        if (items.isEmpty()) {
            val deleteTask = client.deleteRecommendationsClusters()
            return publishAndProvideResult(deleteTask)
        }
        val publishTask: Task<Void> = client.publishRecommendationClusters(
            clusterRequestFactory.constructRecommendationClustersRequest(items)
        )
        return publishAndProvideResult(publishTask)
    }

    private suspend fun publishFeatured(): ListenableWorker.Result {
        val workspaces = EngageWorker.featuredWorkspacesOverrideForTest?.invoke()
            ?: clusterRequestFactory.getFeaturedWorkspaces()
        val presets = EngageWorker.featuredPresetsOverrideForTest?.invoke()
            ?: clusterRequestFactory.getFeaturedData()
        if (workspaces.isEmpty() && presets.isEmpty()) {
            val deleteTask = client.deleteFeaturedCluster()
            return publishAndProvideResult(deleteTask)
        }
        val publishTask: Task<Void> = client.publishFeaturedCluster(
            clusterRequestFactory.constructFeaturedClusterRequest(workspaces, presets)
        )
        return publishAndProvideResult(publishTask)
    }

    private suspend fun publishContinuation(): ListenableWorker.Result {
        val continuationItems = EngageWorker.continuationOverrideForTest?.invoke()
            ?: clusterRequestFactory.getContinuationData()
        // Empty Continuation Guard: delete the cluster instead of publishing an empty one.
        if (continuationItems.isEmpty()) {
            val deleteTask = client.deleteContinuationCluster()
            return publishAndProvideResult(deleteTask)
        }

        val publishTask: Task<Void> = client.publishContinuationCluster(
            clusterRequestFactory.constructContinuationClusterRequest(continuationItems)
        )
        return publishAndProvideResult(publishTask)
    }

    private suspend fun publishUserAccountManagement(): ListenableWorker.Result {
        val publishTask: Task<Void>
        if (isAccountSignedIn()) {
            publishTask = client.deleteUserManagementCluster()
            return publishAndProvideResult(publishTask)
        } else {
            publishTask = client.publishUserAccountManagementRequest(
                clusterRequestFactory.constructUserAccountManagementClusterRequest()
            )
            return try {
                publishTask.await()
                updatePublishStatus(AppEngagePublishStatusCode.NOT_PUBLISHED_REQUIRES_SIGN_IN)
                ListenableWorker.Result.success()
            } catch (publishException: Exception) {
                handlePublishException(publishException)
            }
        }
    }

    private fun isAccountSignedIn(): Boolean {
        return try {
            FirebaseAuth.getInstance().currentUser != null
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun publishAndProvideResult(publishTask: Task<Void>): ListenableWorker.Result {
        return try {
            publishTask.await()
            updatePublishStatus(AppEngagePublishStatusCode.PUBLISHED)
            ListenableWorker.Result.success()
        } catch (publishException: Exception) {
            handlePublishException(publishException)
        }
    }

    private fun handlePublishException(publishException: Exception): ListenableWorker.Result {
        val appEngageException = publishException as? AppEngageException
        if (appEngageException != null) {
            logPublishing(appEngageException)
            val errorStatusCode = when (appEngageException.errorCode) {
                AppEngageErrorCode.SERVICE_CALL_INVALID_ARGUMENT,
                AppEngageErrorCode.SERVICE_CALL_PERMISSION_DENIED ->
                    AppEngagePublishStatusCode.NOT_PUBLISHED_CLIENT_ERROR

                else ->
                    AppEngagePublishStatusCode.NOT_PUBLISHED_SERVICE_ERROR
            }
            updatePublishStatus(errorStatusCode)
            return if (isErrorRecoverable(appEngageException)) {
                ListenableWorker.Result.retry()
            } else {
                ListenableWorker.Result.failure()
            }
        }
        return ListenableWorker.Result.failure()
    }

    private fun updatePublishStatus(statusCode: Int) {
        client.updatePublishStatus(
            PublishStatusRequest.Builder().setStatusCode(statusCode).build()
        ).addOnSuccessListener {
            Log.i(TAG, "Successfully updated publish status code to $statusCode")
        }.addOnFailureListener { exception ->
            Log.e(TAG, "Failed to update publish status code to $statusCode: ${exception.message}")
        }
    }

    private fun logPublishing(publishingException: AppEngageException) {
        val message = when (publishingException.errorCode) {
            AppEngageErrorCode.SERVICE_NOT_FOUND -> "Service not found"
            AppEngageErrorCode.SERVICE_CALL_EXECUTION_FAILURE -> "Execution failure"
            AppEngageErrorCode.SERVICE_NOT_AVAILABLE -> "Service not available"
            AppEngageErrorCode.SERVICE_CALL_PERMISSION_DENIED -> "Permission denied"
            AppEngageErrorCode.SERVICE_CALL_INVALID_ARGUMENT -> "Invalid argument"
            AppEngageErrorCode.SERVICE_CALL_INTERNAL -> "Internal error"
            AppEngageErrorCode.SERVICE_CALL_RESOURCE_EXHAUSTED -> "Resource exhausted"
            else -> "Unknown error: ${publishingException.errorCode}"
        }
        Log.d(TAG, message)
    }

    private fun isErrorRecoverable(publishingException: AppEngageException): Boolean {
        return when (publishingException.errorCode) {
            AppEngageErrorCode.SERVICE_CALL_EXECUTION_FAILURE,
            AppEngageErrorCode.SERVICE_CALL_INTERNAL,
            AppEngageErrorCode.SERVICE_CALL_RESOURCE_EXHAUSTED -> true
            AppEngageErrorCode.SERVICE_NOT_FOUND,
            AppEngageErrorCode.SERVICE_CALL_INVALID_ARGUMENT,
            AppEngageErrorCode.SERVICE_CALL_PERMISSION_DENIED,
            AppEngageErrorCode.SERVICE_NOT_AVAILABLE -> false
            else -> false
        }
    }

    companion object {
        private const val TAG = "EngageWorker"
    }
}
