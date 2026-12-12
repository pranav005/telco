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
    docker build -t catalog-service .
    ```

4. API Endpoints:
    -Get all products: GET /products
    -Add a new product: POST /products
    -Get a product by ID: GET /products/{id}

5. Run Tests:
To run the tests, you can use the following command while the docker container is running:
   ```
   ./mvnw test
   ```


