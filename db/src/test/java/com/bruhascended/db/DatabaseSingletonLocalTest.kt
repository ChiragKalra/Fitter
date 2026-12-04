package com.bruhascended.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bruhascended.db.activity.ActivityEntryDatabaseFactory
import com.bruhascended.db.food.FoodEntryDatabaseFactory
import com.bruhascended.db.friends.FriendDatabaseFactory
import com.bruhascended.db.routine.RoutineDatabaseFactory
import com.bruhascended.db.score.DailyScoreDatabaseFactory
import com.bruhascended.db.weight.WeightEntryDatabaseFactory
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every factory must hand out one process-wide [androidx.room.RoomDatabase].
 *
 * Room's `InvalidationTracker` only notifies observers registered on the *same* instance, so a
 * second instance makes background writes (auto-routines, Health Connect imports) invisible to the
 * LiveData/Flow/PagingSource feeding the journal until the process restarts.
 */
@RunWith(RobolectricTestRunner::class)
class DatabaseSingletonLocalTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun foodFactoryReturnsSingleton() = assertSame(
        "FoodEntryDatabaseFactory must return a singleton instance",
        FoodEntryDatabaseFactory(context).allowMainThreadOperations(true).build(),
        FoodEntryDatabaseFactory(context).allowMainThreadOperations(true).build(),
    )

    @Test
    fun activityFactoryReturnsSingleton() = assertSame(
        "ActivityEntryDatabaseFactory must return a singleton instance",
        ActivityEntryDatabaseFactory(context).allowMainThreadOperations(true).build(),
        ActivityEntryDatabaseFactory(context).allowMainThreadOperations(true).build(),
    )

    @Test
    fun weightFactoryReturnsSingleton() = assertSame(
        "WeightEntryDatabaseFactory must return a singleton instance",
        WeightEntryDatabaseFactory(context).allowMainThreadOperations(true).build(),
        WeightEntryDatabaseFactory(context).allowMainThreadOperations(true).build(),
    )

    @Test
    fun dailyScoreFactoryReturnsSingleton() = assertSame(
        "DailyScoreDatabaseFactory must return a singleton instance",
        DailyScoreDatabaseFactory(context).build(),
        DailyScoreDatabaseFactory(context).build(),
    )

    @Test
    fun routineFactoryReturnsSingleton() = assertSame(
        "RoutineDatabaseFactory must return a singleton instance",
        RoutineDatabaseFactory(context).allowMainThreadOperations(true).build(),
        RoutineDatabaseFactory(context).allowMainThreadOperations(true).build(),
    )

    @Test
    fun friendFactoryReturnsSingleton() = assertSame(
        "FriendDatabaseFactory must return a singleton instance",
        FriendDatabaseFactory(context).allowMainThreadOperations(true).build(),
        FriendDatabaseFactory(context).allowMainThreadOperations(true).build(),
    )
}
