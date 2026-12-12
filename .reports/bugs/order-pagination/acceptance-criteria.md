# Bug 7: Bound admin order listing

- Branch: `fix/bug-code-review-11-12-2026`.
- Given GET /api/v1/orders/admin/all without paging parameters, then return page 0 with size 20.
- Given page >= 0 and size between 1 and 100, then fetch that database page and map only its content.
- Given an invalid page/size, then reject with BadRequestException before executing the list query.
- Sort in the database by createdAt DESC, id DESC. The id tie-breaker makes equal timestamps deterministic for unchanged data; offset pages are not a snapshot under concurrent insertions.
- Preserve ADMIN/STAFF access policy and each OrderResponse field.
- Scope: admin order listing. Personal history and withdrawal pagination remain follow-ups.

## API contract change

Before: data is an array containing all orders.

After: data is a Page object; read orders from data.content and pagination metadata from data.number, data.size, data.totalElements and data.totalPages.

Example: GET /api/v1/orders/admin/all?page=0&size=20.

Frontend must adapt to data.content. Existing getMyOrders contract is unchanged. No frontend checkout is present in this task.

## Tests added/updated

- OrderServiceImplTest verifies a bounded pageable query with database sort and rejects invalid bounds.
- OrderPaginationContractTest verifies the MVC response shape, defaults and forwarded parameters; standalone MVC does not exercise authorization.
- Actual database paging/concurrency and deployment integration are not yet verified.
