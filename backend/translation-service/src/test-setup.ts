// Keep importing the Express app side-effect free while Node's test runner loads it.
process.env.NODE_ENV = "test";
