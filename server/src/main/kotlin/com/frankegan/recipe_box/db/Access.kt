package com.frankegan.recipe_box.db

import com.frankegan.recipe_box.ApiException
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.util.UUID

/** Returns the box, or 404 if it doesn't exist or the user isn't a member (we don't reveal which). */
fun JdbcTransaction.requireMember(userId: UUID, boxId: UUID): ResultRow =
    (RecipeBoxes innerJoin BoxMembers)
        .selectAll()
        .where { (RecipeBoxes.id eq boxId) and (BoxMembers.userId eq userId) }
        .singleOrNull()
        ?: throw ApiException(HttpStatusCode.NotFound, "Box not found.")
