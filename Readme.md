1. Catalog-service is a microservice that provides a catalog of products for an e-commerce application. 

2. Technologies used in this service include:
- Spring Boot, Java, and Maven for building the application
- PostgreSQL for the database
- Flyway for database migrations
- Docker for containerization
- Testcontainers for integration testing

3. How to run the service:
    1. Clone the repository to your local machine.
    2. Make sure you have Docker installed and running on your machine.
    3. Build the Docker image by running the following command in the root directory of the project:
    ```
    docker compose up -d --build
    ```

4. API Endpoints:
    -Get all products: GET /products
    -Add a new product: POST /products
    -Get a product by ID: GET /products/{id}

5. Run Tests:
To run the tests, make sure Docker is running (Testcontainers starts the databases and Kafka the tests need; the compose stack does not have to be up), then run the following command in a service directory:
   ```
   ./mvnw test
   ```


